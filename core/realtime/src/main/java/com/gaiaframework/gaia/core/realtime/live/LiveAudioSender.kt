package com.gaiaframework.gaia.core.realtime.live

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.WebSocket
import okio.ByteString

/** Only the current capture frame is retained. Never wait under the call lock. */
internal class LiveAudioSender(
    private val writeGate: Any,
    private val active: () -> Boolean,
    private val socket: () -> WebSocket?,
    private val encode: (ByteArray) -> ByteString,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var muteGeneration = 0L

    fun markMuted() {
        synchronized(writeGate) { muteGeneration++ }
    }

    private fun stale(
        expected: WebSocket?,
        current: WebSocket?,
    ) = !active() || (expected != null && expected !== current)

    private fun sendReady(
        current: WebSocket,
        bytes: ByteArray,
        retry: Boolean,
        deadline: Long,
        generation: Long,
    ): Boolean {
        // A drained socket is healthy. Drop an expired retry before encoding it,
        // without spending a sequence number or tearing down the live call.
        if (retry && nowMs() >= deadline) return true
        if (retry && generation != muteGeneration) bytes.fill(0)
        return current.send(encode(bytes))
    }

    suspend fun send(bytes: ByteArray): Boolean {
        val context = currentCoroutineContext()
        var waitingOn: WebSocket? = null
        var generation = 0L
        var deadline = 0L
        while (true) {
            val waitMs =
                synchronized(writeGate) {
                    context.ensureActive()
                    val candidate = socket()
                    if (stale(waitingOn, candidate)) return true
                    val current = candidate ?: return false
                    if (current.queueSize() <= MAXIMUM_SEND_QUEUE) {
                        return sendReady(current, bytes, waitingOn != null, deadline, generation)
                    }

                    // Let a transient writer stall clear before failing the connection.
                    // Encoding later keeps cancelled frames out of the protocol sequence.
                    val now = nowMs()
                    if (waitingOn == null) {
                        waitingOn = current
                        generation = muteGeneration
                        deadline = now + MAXIMUM_WAIT_MS
                    }
                    if (now >= deadline) return false
                    minOf(RECHECK_MS, deadline - now)
                }
            delay(waitMs)
        }
    }

    private companion object {
        const val MAXIMUM_SEND_QUEUE = 4_832L
        const val MAXIMUM_WAIT_MS = 80L
        const val RECHECK_MS = 10L
    }
}
