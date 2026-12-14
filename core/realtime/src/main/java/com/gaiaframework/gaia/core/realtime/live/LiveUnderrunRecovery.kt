package com.gaiaframework.gaia.core.realtime.live

/**
 * Recover only time lost to a drained device followed by a measured catch-up burst.
 * Evaluate on a copy and commit with the packet: pressure retries must not create progress.
 */
internal data class LiveUnderrunRecovery(
    private var lastInputMs: Long? = null,
    private var lastPlayed: Long = 0,
    private var drainedAt: Long = 0,
    private var remaining: Long = 0,
    private var lastProgressMs: Long? = null,
    private var burst: Boolean = false,
    private var quietSamples: Int = 0,
) {
    fun canSkipDither(
        position: LivePlaybackPosition,
        bytes: ByteArray,
        nowMs: Long,
    ): Boolean {
        val delta = position.playedSamples - lastPlayed
        val elapsed = lastInputMs?.let { nowMs - it } ?: 0
        lastInputMs = nowMs
        lastPlayed = position.playedSamples

        if (elapsed >= GAP_MS) measureDrain(position, elapsed, delta)
        if (remaining == 0L) return false
        if (delta > 0 && lastPlayed > drainedAt) lastProgressMs = nowMs
        if (position.queuedSamples >= BURST_SAMPLES) burst = true
        if (expired(position)) {
            remaining = 0
            return false
        }

        return consumeDither(bytes, nowMs)
    }

    private fun measureDrain(
        position: LivePlaybackPosition,
        elapsed: Long,
        delta: Long,
    ) {
        burst = false
        quietSamples = 0
        lastProgressMs = null
        drainedAt = position.playedSamples + position.queuedSamples
        remaining =
            if (position.queuedSamples == 0L && delta > 0) {
                (elapsed * RATE / 1_000 - delta).coerceIn(0L, RATE.toLong())
            } else {
                0L
            }
    }

    private fun expired(position: LivePlaybackPosition): Boolean =
        if (burst) {
            position.queuedSamples < STARTUP_SAMPLES
        } else {
            position.playedSamples + position.queuedSamples - drainedAt >= RATE
        }

    private fun consumeDither(
        bytes: ByteArray,
        nowMs: Long,
    ): Boolean {
        for (index in bytes.indices step 2) {
            val sample = (bytes[index + 1].toInt() shl 8) or (bytes[index].toInt() and 255)
            if (sample !in -1..1) {
                quietSamples = 0
                return false
            }
        }
        val samples = bytes.size / 2
        val sustained = quietSamples >= STARTUP_SAMPLES
        quietSamples = minOf(STARTUP_SAMPLES, quietSamples + samples)
        val recentProgress = lastProgressMs?.let { nowMs - it < PRESSURE_BUDGET_MS } == true
        val withinBudget = samples <= STARTUP_SAMPLES && samples <= remaining
        val recovering = burst && recentProgress
        if (!recovering || !sustained || !withinBudget) return false

        remaining -= samples
        return true
    }

    private companion object {
        const val GAP_MS = 400L
        const val BURST_SAMPLES = GAP_MS * RATE / 1_000
    }
}
