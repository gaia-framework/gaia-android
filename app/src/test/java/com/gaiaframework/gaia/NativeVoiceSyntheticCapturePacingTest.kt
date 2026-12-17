package com.gaiaframework.gaia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeVoiceSyntheticCapturePacingTest {
    @Test
    fun delayedDispatcherCannotCompressThreeRetainedFramesIntoSendQueue() {
        val pacing = NativeVoiceSyntheticCapturePacing(0)
        val sends = mutableListOf<Long>()
        var nowMs = 0L
        repeat(5) { index ->
            if (index == 1) nowMs = 120
            nowMs += pacing.delayBeforeCaptureMs(nowMs * MILLION)
            pacing.captureStarted(nowMs * MILLION)
            sends.add(nowMs)
            pacing.captureCompleted(nowMs * MILLION)
        }

        assertEquals(listOf(0L, 120L, 157L, 194L, 231L), sends)
        // A 40 ms writer stall cannot retain three 1,952-byte wire frames at these starts.
        assertTrue(sends.maxOf { time -> sends.count { it in time until time + 40 } } * 1_952 < 4_832)
    }

    @Test
    fun onTimeCaptureKeepsExactCadenceWithoutStretchingSource() {
        val pacing = NativeVoiceSyntheticCapturePacing(0)
        var nowMs = 0L
        repeat(18_000) { index ->
            nowMs += pacing.delayBeforeCaptureMs(nowMs * MILLION)
            assertEquals(index * 40L, nowMs)
            pacing.captureStarted(nowMs * MILLION)
            nowMs += 2
            pacing.captureCompleted(nowMs * MILLION)
        }

        assertEquals(719_962L, nowMs)
    }

    @Test
    fun originalCumulativeLagLimitStillRejectsSlowFixture() {
        val pacing = NativeVoiceSyntheticCapturePacing(0)
        pacing.captureStarted(0)

        assertTrue(runCatching { pacing.captureCompleted(240 * MILLION) }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun callbackWorkCountsWithinFrameAndSubmillisecondWaitRoundsUp() {
        val pacing = NativeVoiceSyntheticCapturePacing(0)
        pacing.captureStarted(0)
        pacing.captureCompleted(2 * MILLION)

        assertEquals(38L, pacing.delayBeforeCaptureMs(2 * MILLION))
        assertEquals(1L, pacing.delayBeforeCaptureMs(40 * MILLION - 1))
        assertTrue(runCatching { pacing.captureStarted(37 * MILLION - 1) }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun absoluteDeadlinesAbsorbTimerOversleepWithoutPermanentClockDriftOrCaptureBursts() {
        val pacing = NativeVoiceSyntheticCapturePacing(0)
        val sends = mutableListOf<Long>()
        var nowNs = 0L
        repeat(18_000) { index ->
            nowNs += pacing.delayBeforeCaptureMs(nowNs) * MILLION
            nowNs += if (index % 2 == 0) MILLION else 2 * MILLION
            pacing.captureStarted(nowNs)
            sends.add(nowNs)
            pacing.captureCompleted(nowNs + MILLION / 4)
            assertTrue(nowNs - index * 40 * MILLION < 4 * MILLION)
            nowNs += MILLION / 4
        }
        assertTrue(sends.zipWithNext().all { (first, next) -> next - first >= 37 * MILLION })
        assertTrue(sends.indices.all { index -> index < 2 || sends[index] - sends[index - 2] >= 40 * MILLION })
    }

    @Test
    fun stalledCallbackStillLeavesRoomBeforeTheNextSend() {
        val pacing = NativeVoiceSyntheticCapturePacing(0)
        pacing.captureStarted(0)
        pacing.captureCompleted(16 * MILLION)
        assertEquals(37L, pacing.delayBeforeCaptureMs(16 * MILLION))
        assertTrue(runCatching { pacing.captureStarted(40 * MILLION) }.exceptionOrNull() is IllegalStateException)
        pacing.captureStarted(53 * MILLION)
        pacing.captureCompleted(53 * MILLION)
        assertEquals(37L, pacing.delayBeforeCaptureMs(53 * MILLION))
    }

    @Test
    fun coarseClockRecoveryEndsWhenTheNextFrameIsBackOnTime() {
        val pacing = NativeVoiceSyntheticCapturePacing(0)
        assertTrue(!pacing.needsClockCorrection())
        pacing.captureStarted(0)
        pacing.captureCompleted(0)
        assertTrue(!pacing.needsClockCorrection())
        pacing.captureStarted(51 * MILLION)
        pacing.captureCompleted(51 * MILLION)
        assertTrue(pacing.needsClockCorrection())
        assertEquals(37L, pacing.delayBeforeCaptureMs(51 * MILLION))
        pacing.captureStarted(89 * MILLION)
        pacing.captureCompleted(89 * MILLION)
        assertTrue(!pacing.needsClockCorrection())
    }

    @Test
    fun overdueDispatcherFailsBeforeReleasingAStaleFrame() {
        val pacing = NativeVoiceSyntheticCapturePacing(0)
        pacing.captureStarted(0)
        pacing.captureCompleted(0)
        val failure = runCatching { pacing.captureStarted(241 * MILLION) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertTrue(failure?.message.orEmpty().contains("maxCaptureLagUs=201000"))
    }

    private companion object {
        const val MILLION = 1_000_000L
    }
}
