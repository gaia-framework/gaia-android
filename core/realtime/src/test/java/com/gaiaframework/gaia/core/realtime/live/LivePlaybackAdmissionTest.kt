package com.gaiaframework.gaia.core.realtime.live

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LivePlaybackAdmissionTest {
    private val gate = Any()
    private val accepted = mutableListOf<Int>()
    private val errors = mutableListOf<String>()
    private var available = false
    private var queuedSamples = 0L
    private var attempts = 0

    private fun admission(now: () -> Long) =
        LivePlaybackAdmission(
            writeGate = gate,
            tryPlay = {
                attempts++
                if (available) accepted += it.first().toInt()
                available
            },
            fail = { errors += it },
            queuedSamples = { queuedSamples },
            nowMs = now,
        )

    @Test
    fun capacityRemainsExactlyOneSecondAt24kHz() {
        assertTrue(fitsPlaybackQueue(0, 24_000))
        assertTrue(fitsPlaybackQueue(23_520, 480))
        assertFalse(fitsPlaybackQueue(23_521, 480))
        assertFalse(fitsPlaybackQueue(24_000, 1))
        assertThrows(IllegalArgumentException::class.java) { fitsPlaybackQueue(0, 24_001) }
    }

    @Test
    fun normalOutputDoesNotWaitAndDuplicatesAreIgnored() {
        val output = admission { error("No deadline on the fast path") }
        available = true
        assertNull(output.receive(10, byteArrayOf(1, 1), false))
        assertNull(output.receive(10, byteArrayOf(2, 2), false))
        assertNull(output.receive(11, byteArrayOf(3, 3), true))
        assertEquals(listOf(1), accepted)
        assertEquals(11L, output.receivedSequence)
        assertEquals(1L, output.discardedSamples)
    }

    @Test
    fun temporaryPressureWaitsForProgressBeforeAcknowledgingOnce() =
        runTest {
            val output = admission { testScheduler.currentTime }
            val packet = checkNotNull(output.receive(5, byteArrayOf(5, 0), false))
            val read = async { output.await(packet) }
            delay(45)
            assertEquals(-1L, output.receivedSequence)
            assertTrue(accepted.isEmpty())
            available = true
            read.await()
            assertEquals(50L, testScheduler.currentTime)
            assertEquals(5L, output.receivedSequence)
            assertNull(output.receive(6, byteArrayOf(6, 0), false))
            assertEquals(listOf(5, 6), accepted)
            assertEquals(0L, output.discardedSamples)
            assertTrue(errors.isEmpty())
        }

    @Test
    fun sustainedOverflowStopsAt100msAndDoesNotQueueAnotherFrame() =
        runTest {
            val output = admission { testScheduler.currentTime }
            val packet = checkNotNull(output.receive(8, byteArrayOf(8, 0), false))
            assertThrows(IllegalStateException::class.java) { output.receive(9, byteArrayOf(9, 0), false) }
            output.await(packet)
            assertEquals(100L, testScheduler.currentTime)
            assertEquals(listOf(LIVE_PLAYBACK_RETRY), errors)
            assertTrue(packet.bytes.all { it == 0.toByte() })
            assertEquals(8L, output.receivedSequence)
            assertEquals(1L, output.discardedSamples)
            assertTrue(accepted.isEmpty())
        }

    @Test
    fun delayedWakeupCannotAdmitExpiredAudio() =
        runTest {
            var now = 0L
            val output = admission { now }
            val packet = checkNotNull(output.receive(8, byteArrayOf(8, 0), false))
            now = 101
            available = true
            output.await(packet)
            assertEquals(listOf(LIVE_PLAYBACK_RETRY), errors)
            assertTrue(accepted.isEmpty())
        }

    @Test
    fun outputMuteClearOrTeardownInvalidatesPendingPacketEvenIfImmediatelyResumed() =
        runTest {
            val output = admission { testScheduler.currentTime }
            val packet = checkNotNull(output.receive(13, byteArrayOf(9, 0, 8, 0), false))
            val read = async { output.await(packet) }
            delay(15)
            output.clear()
            output.clear()
            available = true
            read.await()
            assertEquals(2, attempts)
            assertEquals(2L, output.discardedSamples)
            assertEquals(13L, output.receivedSequence)
            assertTrue(packet.bytes.all { it == 0.toByte() })
            assertTrue(accepted.isEmpty())
            assertTrue(errors.isEmpty())
        }

    @Test
    fun oldReaderCannotReplayOrClearNewConnectionPacket() =
        runTest {
            val output = admission { testScheduler.currentTime }
            val old = checkNotNull(output.receive(10, byteArrayOf(1, 0), false))
            val prior = async { output.await(old) }
            delay(15)
            output.reset()
            val current = checkNotNull(output.receive(10, byteArrayOf(2, 0), false))
            available = true
            prior.await()
            output.await(current)
            assertEquals(listOf(2), accepted)
            assertEquals(0L, output.discardedSamples)
            assertTrue(errors.isEmpty())
        }

    @Test
    fun pressureBudgetIsSharedUntilQueueDrainsBelowTarget() =
        runTest {
            val output = admission { testScheduler.currentTime }
            queuedSamples = 23_000
            val first = checkNotNull(output.receive(1, byteArrayOf(1, 0), false))
            val read = async { output.await(first) }
            delay(55)
            available = true
            read.await()
            available = false
            val second = checkNotNull(output.receive(2, byteArrayOf(2, 0), false))
            output.await(second)
            assertEquals(100L, testScheduler.currentTime)
            assertEquals(listOf(LIVE_PLAYBACK_RETRY), errors)
        }

    @Test
    fun returnToHalfSecondRestoresPressureBudget() =
        runTest {
            val output = admission { testScheduler.currentTime }
            queuedSamples = 23_000
            val first = checkNotNull(output.receive(1, byteArrayOf(1, 0), false))
            val read = async { output.await(first) }
            delay(55)
            available = true
            read.await()
            queuedSamples = 12_000
            assertNull(output.receive(2, byteArrayOf(2, 0), false))
            available = false
            val second = checkNotNull(output.receive(3, byteArrayOf(3, 0), false))
            output.await(second)
            assertEquals(160L, testScheduler.currentTime)
            assertEquals(listOf(LIVE_PLAYBACK_RETRY), errors)
        }

    @Test
    fun cancellationDiscardsOnlyTheUnacceptedPacket() =
        runTest {
            val output = admission { testScheduler.currentTime }
            val packet = checkNotNull(output.receive(9, byteArrayOf(1, 0), false))
            val prior = async { output.await(packet) }
            delay(15)
            prior.cancelAndJoin()
            available = true
            assertNull(output.receive(10, byteArrayOf(2, 0), false))
            assertEquals(listOf(2), accepted)
            assertEquals(1L, output.discardedSamples)
            assertTrue(errors.isEmpty())
        }
}
