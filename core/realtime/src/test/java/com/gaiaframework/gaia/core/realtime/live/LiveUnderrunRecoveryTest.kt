package com.gaiaframework.gaia.core.realtime.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveUnderrunRecoveryTest {
    private val recovery = LiveUnderrunRecovery()

    private fun frame(
        played: Long,
        queued: Long,
        time: Long,
        size: Int = 2_400,
        signal: Int = 0,
    ): Boolean {
        val bytes = ByteArray(size * 2)
        bytes[bytes.lastIndex - 1] = signal.toByte()
        bytes[bytes.lastIndex] = (signal shr 8).toByte()
        return recovery.canSkipDither(LivePlaybackPosition(played, queued, 0), bytes, time)
    }

    private fun drainAndBurst(
        gap: Long = 500,
        residual: Long = 0,
    ) {
        assertFalse(frame(0, 0, 0))
        assertFalse(frame(2_400 - residual, residual, gap))
        for (index in 1L..4L) {
            assertFalse(frame(2_400 - residual, residual + 2_400 * index, gap + index))
        }
    }

    @Test
    fun onlyMeasuredDrainAndResumptionCanSkipDither() {
        drainAndBurst()
        assertFalse(frame(2_400, 12_000, 505))
        assertTrue(frame(2_640, 14_160, 510, 866, -1))
        assertTrue(frame(2_880, 13_920, 520, 866, 1))
        assertFalse(frame(2_880, 13_920, 620, 866))
    }

    @Test
    fun noRecoveryForPacketsOnTimeOrShortNetworkGaps() {
        drainAndBurst(gap = 399)
        assertFalse(frame(2_640, 11_760, 409))
    }

    @Test
    fun noRecoveryIfOneSampleRemainedQueuedDuringGap() {
        drainAndBurst(residual = 1)
        assertFalse(frame(2_640, 11_760, 510))
    }

    @Test
    fun oneNonDitherSamplePreservesWholeFrameAndRestartsQuietLeadIn() {
        drainAndBurst()
        assertFalse(frame(2_640, 11_760, 510, signal = 2))
        assertFalse(frame(2_880, 13_920, 520, signal = -2))
        assertFalse(frame(3_120, 16_080, 530))
        assertFalse(frame(3_360, 18_240, 540))
        assertTrue(frame(3_600, 20_400, 550))
    }

    @Test
    fun neverSkipsMoreThanMeasuredGapAndNeverCommitsFailedAttempts() {
        drainAndBurst()
        repeat(6) {
            val retry = recovery.copy()
            assertTrue(retry.canSkipDither(LivePlaybackPosition(2_640, 11_760, 0), ByteArray(4_800), 510))
        }
        // 500 ms gap minus 100 ms already buffered: exactly 9,600 samples.
        repeat(4) {
            assertTrue(frame(2_640, 11_760, 510))
        }
        assertFalse(frame(2_640, 11_760, 510, size = 1))
    }

    @Test
    fun largePacketsOrReturnToNormalLatencyCannotBeTrimmed() {
        drainAndBurst()
        assertFalse(frame(2_640, 11_760, 510, size = 3_601))
        assertFalse(frame(14_402, 3_599, 850))
        assertFalse(frame(14_600, 12_000, 870))
    }

    @Test
    fun silenceAfterDrainWithoutCatchUpBurstIsPreserved() {
        assertFalse(frame(0, 0, 0))
        assertFalse(frame(2_400, 0, 500))
        repeat(12) {
            assertFalse(frame(2_400L + it * 2_400L, 2_400, 600L + it * 100L))
        }
        assertFalse(frame(29_000, 12_000, 1_720))
    }
}
