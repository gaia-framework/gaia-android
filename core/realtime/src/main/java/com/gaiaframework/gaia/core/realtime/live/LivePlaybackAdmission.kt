package com.gaiaframework.gaia.core.realtime.live

import kotlinx.coroutines.delay

internal const val PRESSURE_BUDGET_MS = 100L
internal const val LIVE_PLAYBACK_RETRY = "Audio playback couldn't keep up. Check your audio output and start a new call."

/**
 * The socket reader owns at most its current packet. Acknowledgements only advance when
 * playback accepts it or it is explicitly discarded. Lifecycle changes use the same gate.
 */
internal class LivePlaybackAdmission(
    private val writeGate: Any,
    private val tryPlay: (ByteArray) -> Boolean,
    private val fail: (String) -> Unit,
    private val queuedSamples: () -> Long,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    class Pending(
        val sequence: Long,
        val bytes: ByteArray,
        val deadline: Long,
    )

    var receivedSequence = -1L
        private set
    var discardedSamples = 0L
        private set
    private var waiting: Pending? = null
    private var remainingWaitMs = PRESSURE_BUDGET_MS

    fun receive(
        sequence: Long,
        bytes: ByteArray,
        muted: Boolean,
    ): Pending? =
        synchronized(writeGate) {
            check(waiting == null)
            when {
                sequence <= receivedSequence -> bytes.fill(0)
                muted -> discard(sequence, bytes)
                tryPlay(bytes) -> accepted(sequence)
                remainingWaitMs <= 0 -> {
                    discard(sequence, bytes)
                    error(LIVE_PLAYBACK_RETRY)
                }
                else -> return@synchronized Pending(sequence, bytes, nowMs() + remainingWaitMs).also { waiting = it }
            }
            null
        }

    suspend fun await(packet: Pending) {
        try {
            while (true) {
                delay((packet.deadline - nowMs()).coerceIn(0L, RECHECK_MS))
                synchronized(writeGate) {
                    if (waiting !== packet) return
                    val now = nowMs()
                    val accepted = runCatching { now <= packet.deadline && tryPlay(packet.bytes) }
                    if (accepted.getOrDefault(false)) {
                        remainingWaitMs = packet.deadline - now
                        accepted(packet.sequence)
                        waiting = null
                        return
                    }
                    if (accepted.isFailure || now >= packet.deadline) {
                        clear()
                        fail(LIVE_PLAYBACK_RETRY)
                        return
                    }
                }
            }
        } finally {
            synchronized(writeGate) { if (waiting === packet) clear() }
        }
    }

    private fun accepted(sequence: Long) {
        receivedSequence = sequence
        if (remainingWaitMs < PRESSURE_BUDGET_MS && queuedSamples() <= RATE / 2) remainingWaitMs = PRESSURE_BUDGET_MS
    }

    fun clear(): Unit =
        synchronized(writeGate) {
            remainingWaitMs = PRESSURE_BUDGET_MS
            waiting?.let { discard(it.sequence, it.bytes) }
            waiting = null
        }

    fun reset(): Unit =
        synchronized(writeGate) {
            clear()
            receivedSequence = -1
            discardedSamples = 0
        }

    private fun discard(
        sequence: Long,
        bytes: ByteArray,
    ) {
        bytes.fill(0)
        receivedSequence = sequence
        discardedSamples += bytes.size / 2
    }

    private companion object {
        const val RECHECK_MS = 10L
    }
}
