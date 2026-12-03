package com.gaiaframework.gaia.feature.transcription

import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionConnection
import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionFactory
import com.gaiaframework.gaia.core.domain.features.TranscriptTurns
import com.gaiaframework.gaia.core.domain.features.TranscriptionAudioInput
import com.gaiaframework.gaia.core.model.LiveTranscriptEvent
import com.gaiaframework.gaia.core.model.TranscriptionLimits
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

internal class TranscriptionLiveSession(
    private val factory: LiveTranscriptionFactory,
    private val audio: TranscriptionAudioInput,
) {
    private var connection: LiveTranscriptionConnection? = null
    private var stopSignal = CompletableDeferred<Unit>()
    private var stopping = false

    fun stop() {
        stopping = true
        audio.stop()
        stopSignal.complete(Unit)
    }

    fun commit() {
        connection?.commit()
    }

    fun close() {
        stop()
        runCatching { connection?.cancel() }
        connection?.close()
        connection = null
    }

    suspend fun run(
        initial: TranscriptionUiState,
        update: (TranscriptionUiState.() -> TranscriptionUiState) -> Unit,
    ) = coroutineScope {
        stopping = false
        stopSignal = CompletableDeferred()
        val socket = factory.connect(this)
        connection = socket
        val incoming = Incoming()
        val reader = observe(socket, incoming, update)
        try {
            socket.configure(initial.options())
            val limits = withTimeout(20_000) { incoming.configured.await().limits } ?: checkNotNull(initial.capabilities).limits
            update { copy(phase = TranscriptPhase.Listening) }
            val producer = launch { produce(initial, limits, socket) }
            val timer = startTimer(initial, limits, update)
            stopSignal.await()
            audio.stop()
            withTimeout(20_000) { producer.join() }
            update { copy(phase = TranscriptPhase.Finalizing) }
            if (!incoming.stopped.isCompleted) socket.finalizeInput()
            val complete =
                withTimeoutOrNull(limits.finalizationMs.coerceIn(1_000, 120_000) + 5_000) {
                    incoming.stopped.await()
                } == true &&
                    !incoming.turns.provisional
            timer.cancel()
            update {
                copy(
                    phase = if (complete) TranscriptPhase.Completed else TranscriptPhase.Incomplete,
                    provisional = !complete && incoming.turns.provisional,
                    error = if (complete) null else "Some audio could not be finalized. Received text is still available.",
                )
            }
        } finally {
            audio.stop()
            reader.cancel()
            socket.close()
            connection = null
        }
    }

    private fun CoroutineScope.observe(
        socket: LiveTranscriptionConnection,
        incoming: Incoming,
        update: (TranscriptionUiState.() -> TranscriptionUiState) -> Unit,
    ) = launch {
        socket.events.collect { event ->
            if (incoming.turns.accept(event)) handle(event, incoming)
            update {
                copy(
                    result = incoming.turns.result(),
                    provisional = incoming.turns.provisional,
                    provisionalText = incoming.turns.provisionalText,
                )
            }
        }
        check(incoming.stopped.isCompleted) { "The connection ended before the transcript was finalized." }
    }

    private suspend fun produce(
        initial: TranscriptionUiState,
        limits: TranscriptionLimits,
        socket: LiveTranscriptionConnection,
    ) {
        val source = if (initial.form.microphone) audio.microphone() else audio.replay(checkNotNull(initial.audio))
        val maximum = minOf(limits.maxFrameBytes.coerceAtLeast(2), 4_800) / 2 * 2
        source.buffer(0).takeWhile { !stopping }.collect { bytes ->
            var offset = 0
            while (offset < bytes.size) {
                val end = minOf(offset + maximum, bytes.size)
                socket.audio(bytes.copyOfRange(offset, end))
                offset = end
            }
        }
        stopSignal.complete(Unit)
    }

    private fun CoroutineScope.startTimer(
        initial: TranscriptionUiState,
        limits: TranscriptionLimits,
        update: (TranscriptionUiState.() -> TranscriptionUiState) -> Unit,
    ) = launch {
        val maximum = minOf(limits.sessionMs, initial.model?.maxSessionMs ?: Long.MAX_VALUE)
        var elapsed = 0L
        while (elapsed * 1_000 < maximum) {
            delay(1_000)
            elapsed++
            update { copy(elapsedSeconds = elapsed) }
        }
        stop()
    }

    private fun handle(
        event: LiveTranscriptEvent,
        incoming: Incoming,
    ) {
        when (event.type) {
            "transcription.configured" -> incoming.configured.complete(event)
            "transcription.stopped" -> {
                incoming.stopped.complete(event.complete == true)
                stop()
            }
            "transcription.failure" -> error("The transcription provider could not finish this session.")
        }
    }

    private class Incoming {
        val configured = CompletableDeferred<LiveTranscriptEvent>()
        val stopped = CompletableDeferred<Boolean>()
        val turns = TranscriptTurns()
    }
}
