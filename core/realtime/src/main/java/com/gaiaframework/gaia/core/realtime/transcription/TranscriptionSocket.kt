package com.gaiaframework.gaia.core.realtime.transcription

import android.util.Base64
import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionConnection
import com.gaiaframework.gaia.core.model.LiveTranscriptEvent
import com.gaiaframework.gaia.core.model.TranscriptionLimits
import com.gaiaframework.gaia.core.model.TranscriptionOptions
import com.gaiaframework.gaia.core.network.dto.LiveTranscriptEventDto
import com.gaiaframework.gaia.core.network.wireConfiguration
import com.gaiaframework.gaia.core.realtime.SocketAuthorization
import com.gaiaframework.gaia.core.realtime.SocketAuthorizationFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException

/** One user-owned connection. Never reconnect or replay microphone audio automatically. */
internal class TranscriptionSocket(
    private val scope: CoroutineScope,
    private val authorizationFactory: SocketAuthorizationFactory,
    private val json: Json,
) : WebSocketListener(),
    LiveTranscriptionConnection {
    private var socket: WebSocket? = null
    private var authorization: SocketAuthorization? = null
    private val incoming = Channel<LiveTranscriptEvent>(128)
    val opened = CompletableDeferred<Unit>()
    override val events = incoming.receiveAsFlow()

    fun attach(value: WebSocket) {
        socket = value
    }

    override fun onOpen(
        webSocket: WebSocket,
        response: Response,
    ) {
        socket = webSocket
        authorization = authorizationFactory.create(scope, webSocket) { fail() }
        opened.complete(Unit)
    }

    override fun onMessage(
        webSocket: WebSocket,
        text: String,
    ) {
        if (text.length > MAX_EVENT_CHARS) return fail()
        if (authorization?.consume(text) == true) return
        val event = runCatching { json.decodeFromString<LiveTranscriptEventDto>(text).model() }.getOrNull() ?: return fail()
        if (incoming.trySend(event).isFailure) fail()
    }

    override fun onFailure(
        webSocket: WebSocket,
        t: Throwable,
        response: Response?,
    ) {
        fail()
    }

    override fun onClosed(
        webSocket: WebSocket,
        code: Int,
        reason: String,
    ) {
        incoming.close()
        authorization?.dispose()
        opened.completeExceptionally(IOException("The transcription connection closed."))
    }

    override suspend fun configure(options: TranscriptionOptions) {
        send(
            buildJsonObject {
                put("type", JsonPrimitive("transcription.configure"))
                put("config", options.wireConfiguration())
            }.toString(),
        )
    }

    override suspend fun audio(bytes: ByteArray) {
        withTimeout(5_000) {
            while ((socket?.queueSize() ?: 0L) > MAX_QUEUED_BYTES) delay(20)
        }
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        send(
            buildJsonObject {
                put("type", JsonPrimitive("transcription.audio"))
                put("audio", JsonPrimitive(encoded))
            }.toString(),
        )
    }

    override fun commit() = command("transcription.commit")

    override fun finalizeInput() = command("transcription.stop")

    override fun cancel() = command("transcription.cancel")

    override fun close() {
        authorization?.dispose()
        socket?.cancel()
        socket = null
        incoming.close()
        opened.cancel()
    }

    private fun command(type: String) = send(buildJsonObject { put("type", JsonPrimitive(type)) }.toString())

    private fun send(text: String) {
        check(socket?.send(text) == true) { "The transcription connection is unavailable." }
    }

    private fun fail() {
        val error = IOException("The transcription connection ended unexpectedly. Received text is still available.")
        opened.completeExceptionally(error)
        incoming.close(error)
        authorization?.dispose()
        socket?.cancel()
    }

    private companion object {
        const val MAX_EVENT_CHARS = 1_048_576
        const val MAX_QUEUED_BYTES = 96_000L
    }
}

private fun LiveTranscriptEventDto.model(): LiveTranscriptEvent =
    LiveTranscriptEvent(
        type,
        sessionId,
        sequence,
        itemId,
        previousItemId,
        text,
        complete,
        code,
        speaker,
        startSeconds,
        endSeconds,
        languages.map { it.code },
        limits?.let { TranscriptionLimits(it.sessionMs, it.idleMs, it.finalizationMs, it.maxFrameBytes) },
    )
