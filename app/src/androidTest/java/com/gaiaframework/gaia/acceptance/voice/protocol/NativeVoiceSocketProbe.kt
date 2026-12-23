package com.gaiaframework.gaia

import android.os.Debug
import android.os.Trace
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.atomic.AtomicLong

/** Test-only queue observations. No credentials, message contents or audio samples are retained. */
internal class NativeVoiceSocketProbe {
    @Volatile private var liveSocket: WebSocket? = null

    @Volatile var syntheticTurn: NativeVoiceTurnDiagnostics? = null

    val videoFramesSent = AtomicLong()

    fun disconnectOwnedLiveSocket() {
        checkNotNull(liveSocket).cancel()
    }

    private val peak = AtomicLong()
    private val timing = NativeVoiceSocketTiming()
    private val events = ArrayDeque<String>()

    @Synchronized
    private fun record(
        kind: String,
        size: Long,
        queued: Long,
        accepted: Boolean,
    ) {
        if (events.size == 16) events.removeFirst()
        events.addLast("${System.nanoTime() / 1_000_000}:$kind:size=$size:queued=$queued:accepted=$accepted")
    }

    @Synchronized
    fun summary(): String = "peakSendQueue=${peak.get()};${timing.summary()};events=${events.toList()}"

    private fun observed(socket: WebSocket): WebSocket =
        object : WebSocket by socket {
            override fun queueSize(): Long =
                socket.queueSize().also {
                    peak.updateAndGet { previous -> maxOf(previous, it) }
                    if (it > 4_832) record("queue-read", 0, it, false)
                }

            override fun send(text: String): Boolean {
                val queued = socket.queueSize()

                return socket.send(text).also { accepted ->
                    if (accepted && text.contains("\"type\":\"voice.input.video\"")) videoFramesSent.incrementAndGet()
                    record("control", text.toByteArray().size.toLong(), queued, accepted)
                }
            }

            override fun send(bytes: ByteString): Boolean {
                val queued = socket.queueSize()

                return socket.send(bytes).also { accepted ->
                    syntheticTurn?.observe(bytes, queued, accepted)
                    if (!accepted) record("binary", bytes.size.toLong(), queued, false)
                }
            }
        }

    fun client(delegate: OkHttpClient): OkHttpClient =
        object : OkHttpClient() {
            override fun newWebSocket(
                request: Request,
                listener: WebSocketListener,
            ): WebSocket {
                val observer =
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) = listener.onOpen(observed(webSocket), response)

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val audio = timing.arrival(text)
                            val started = System.nanoTime()
                            val cpu = Debug.threadCpuTimeNanos()
                            Trace.beginSection(if (audio) "GAIA audio callback" else "GAIA control callback")

                            try {
                                listener.onMessage(observed(webSocket), text)
                            } finally {
                                Trace.endSection()
                                timing.completed(System.nanoTime() - started, Debug.threadCpuTimeNanos() - cpu, audio)
                            }
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            bytes: ByteString,
                        ) = listener.onMessage(observed(webSocket), bytes)

                        override fun onClosing(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) = listener.onClosing(observed(webSocket), code, reason)

                        override fun onClosed(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) = listener.onClosed(observed(webSocket), code, reason)

                        override fun onFailure(
                            webSocket: WebSocket,
                            t: Throwable,
                            response: Response?,
                        ) = listener.onFailure(observed(webSocket), t, response)
                    }
                return observed(delegate.newWebSocket(request, observer)).also {
                    if (request.url.encodedPath == "/live") liveSocket = it
                }
            }
        }
}
