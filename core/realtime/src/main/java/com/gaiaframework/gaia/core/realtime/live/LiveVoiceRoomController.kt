package com.gaiaframework.gaia.core.realtime.live

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** One media generation. The call owner supplies fenced control-channel operations. */
internal class LiveVoiceRoomController(
    private val factory: LiveKitVoiceAudioFactory?,
    private val scope: CoroutineScope,
    private val gate: Any,
    private val readiness: (Boolean) -> Unit,
) {
    private var adapter: LiveKitVoiceAudio? = null
    private var connecting: Job? = null
    private var localReady = false
    private var muted = false
    private var outputMuted = false
    var providerReady = false
    var workerReady = false
    val connected: Boolean get() = adapter != null

    fun prepare(
        payload: JsonObject,
        current: () -> Boolean,
        acknowledge: () -> Unit,
        failed: () -> Unit,
    ) {
        val providerWasReady = providerReady
        stop()
        providerReady = providerWasReady
        val rooms = checkNotNull(factory) { "RTC audio is unavailable." }
        lateinit var next: LiveKitVoiceAudio
        val ownsRoom = { adapter === next && current() }
        next =
            rooms.create(scope, changed = { ready ->
                synchronized(gate) {
                    if (ownsRoom()) {
                        localReady = ready
                        refresh()
                    }
                }
            }, failed = {
                synchronized(gate) { if (ownsRoom()) failed() }
            })
        adapter = next
        connecting =
            scope.launch {
                connect(next, payload, ownsRoom, acknowledge, failed)
            }
    }

    private suspend fun connect(
        next: LiveKitVoiceAudio,
        payload: JsonObject,
        ownsRoom: () -> Boolean,
        acknowledge: () -> Unit,
        failed: () -> Unit,
    ) {
        runCatching {
            next.connect(payload)
            synchronized(gate) {
                if (ownsRoom()) acknowledge() else next.stop()
            }
        }.onFailure { error ->
            next.stop()

            if (error is CancellationException) throw error
            synchronized(gate) { if (ownsRoom()) failed() }
        }
    }

    fun refresh() {
        val current = adapter ?: return
        val ready = providerReady && workerReady && localReady
        current.controls(ready, muted, outputMuted)
        readiness(ready)
    }

    fun controls(
        microphoneMuted: Boolean,
        speakerMuted: Boolean,
    ) {
        muted = microphoneMuted
        outputMuted = speakerMuted
        refresh()
    }

    suspend fun report(): RoomPlayback? {
        val current = adapter ?: return null
        val report = current.playback()

        return if (current === adapter) report else null
    }

    fun stop() {
        val previous = adapter
        adapter = null
        connecting?.cancel()
        connecting = null
        previous?.stop()
        localReady = false
        providerReady = false
        workerReady = false
    }
}
