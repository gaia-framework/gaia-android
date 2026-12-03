package com.gaiaframework.gaia

/** Test-only cadence. A delayed dispatcher must not compress retained speech into a burst. */
internal class NativeVoiceSyntheticCapturePacing(
    private val startedNs: Long,
) {
    private var sequence = 0L
    private var previousStartNs: Long? = null
    private var minimumIntervalNs: Long? = null
    private var maximumLagNs = 0L

    fun delayBeforeCaptureMs(nowNs: Long): Long {
        val deadline = maxOf(startedNs + sequence * FRAME_NS, previousStartNs?.plus(MINIMUM_INTERVAL_NS) ?: startedNs)

        return ((deadline - nowNs).coerceAtLeast(0) + MILLION - 1) / MILLION
    }

    fun captureStarted(nowNs: Long) {
        check(nowNs - (startedNs + sequence * FRAME_NS) < MAXIMUM_LAG_NS) {
            "Emulator cannot sustain real-time fixture pacing; ${summary()}"
        }
        previousStartNs?.let { previous ->
            val interval = nowNs - previous

            check(interval >= MINIMUM_INTERVAL_NS) { "Synthetic input cadence compressed" }
            minimumIntervalNs = minOf(minimumIntervalNs ?: interval, interval)
        }
        previousStartNs = nowNs
    }

    fun captureCompleted(nowNs: Long) {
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
