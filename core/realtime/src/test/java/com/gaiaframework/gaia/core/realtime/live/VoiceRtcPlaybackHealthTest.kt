package com.gaiaframework.gaia.core.realtime.live

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceRtcPlaybackHealthTest {
    @Test
    fun missingReceiverHasABoundedRecoveryDeadline() {
        val health = VoiceRtcPlaybackHealth()

        assertEquals(VoiceRtcPlaybackHealth.State.WAITING, health.observe(false, 100))
        assertEquals(VoiceRtcPlaybackHealth.State.WAITING, health.observe(false, 25_099))
        assertEquals(VoiceRtcPlaybackHealth.State.LOST, health.observe(false, 25_100))
    }

    @Test
    fun validQuietReceiverDoesNotExpire() {
        val health = VoiceRtcPlaybackHealth()

        for (now in listOf(0L, 30_000L, 720_000L)) {
            assertEquals(VoiceRtcPlaybackHealth.State.READY, health.observe(true, now))
        }
    }

    @Test
    fun receiverReturningDuringRecoveryStartsAFreshDeadlineForLaterLoss() {
        val health = VoiceRtcPlaybackHealth()

        assertEquals(VoiceRtcPlaybackHealth.State.WAITING, health.observe(false, 0))
        assertEquals(VoiceRtcPlaybackHealth.State.READY, health.observe(true, 24_000))
        assertEquals(VoiceRtcPlaybackHealth.State.WAITING, health.observe(false, 30_000))
        assertEquals(VoiceRtcPlaybackHealth.State.WAITING, health.observe(false, 54_999))
        assertEquals(VoiceRtcPlaybackHealth.State.LOST, health.observe(false, 55_000))
    }

    @Test
    fun startupWaitsForAnActualReceiver() =
        runTest {
            var attempts = 0
            awaitVoiceRtcReceiver(present = { ++attempts == 3 }, stopped = { false })

            assertEquals(3, attempts)
        }

    @Test
    fun stoppedStartupCannotPublishReady() =
        runTest {
            var stopped = false
            val outcome =
                runCatching {
                    awaitVoiceRtcReceiver(present = {
                        stopped = true
                        false
                    }, stopped = { stopped })
                }
            assertTrue(outcome.exceptionOrNull() is IllegalStateException)
        }

    @Test
    fun absentReceiverRetainsTheCallersStartupDeadline() =
        runTest {
            val outcome =
                runCatching {
                    withTimeout(25_000) { awaitVoiceRtcReceiver(present = { false }, stopped = { false }) }
                }
            assertTrue(outcome.exceptionOrNull() is TimeoutCancellationException)
        }
}
