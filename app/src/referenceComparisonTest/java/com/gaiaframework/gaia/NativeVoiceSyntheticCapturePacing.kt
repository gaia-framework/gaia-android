package com.gaiaframework.gaia

/** Test-only cadence. A delayed dispatcher must not compress retained speech into a burst. */
internal class NativeVoiceSyntheticCapturePacing(
    private val startedNs: Long,
) {
    private var sequence = 0L
    private var previousStartNs: Long? = null
    private var earliestNextStartNs = startedNs
    private var minimumIntervalNs: Long? = null
    private var maximumLagNs = 0L

    fun delayBeforeCaptureMs(nowNs: Long): Long {
        val deadline = maxOf(startedNs + sequence * FRAME_NS, earliestNextStartNs)

        return ((deadline - nowNs).coerceAtLeast(0) + MILLION - 1) / MILLION
    }

    fun needsClockCorrection(): Boolean {
        val previous = previousStartNs ?: return false

        return previous - (startedNs + (sequence - 1) * FRAME_NS) >= FRAME_NS / 4
    }

    fun captureStarted(nowNs: Long) {
        maximumLagNs = maxOf(maximumLagNs, nowNs - (startedNs + sequence * FRAME_NS))
        check(maximumLagNs < MAXIMUM_LAG_NS) {
            "Emulator cannot sustain real-time fixture pacing; ${summary()}"
        }
        check(nowNs >= earliestNextStartNs) { "Synthetic input cadence compressed" }
        previousStartNs?.let { previous ->
            val interval = nowNs - previous

            minimumIntervalNs = minOf(minimumIntervalNs ?: interval, interval)
        }
        previousStartNs = nowNs
    }

    fun captureCompleted(nowNs: Long) {
        // A callback can be descheduled before sending its frame. Start-to-start spacing alone
        // could then release two frames too close together when the dispatcher resumes.
        earliestNextStartNs = nowNs + MINIMUM_INTERVAL_NS
        sequence++
        val lag = nowNs - (startedNs + sequence * FRAME_NS)
        maximumLagNs = maxOf(maximumLagNs, lag)

        check(lag < MAXIMUM_LAG_NS) { "Emulator cannot sustain real-time fixture pacing; ${summary()}" }
    }

    fun summary(): String =
        "syntheticFrames=$sequence,minCaptureIntervalUs=${minimumIntervalNs?.div(1_000)},maxCaptureLagUs=${maximumLagNs / 1_000}"

    private companion object {
        const val MILLION = 1_000_000L
        const val FRAME_NS = 40 * MILLION

        // A small phase correction absorbs timer rounding; retained frames never flush in a burst.
        const val MINIMUM_INTERVAL_NS = 37 * MILLION
        const val MAXIMUM_LAG_NS = 200 * MILLION
    }
}
