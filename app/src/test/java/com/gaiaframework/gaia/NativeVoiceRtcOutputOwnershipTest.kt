package com.gaiaframework.gaia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class NativeVoiceRtcOutputOwnershipTest {
    @Test
    fun retiredOutputCannotUpdateActivityCaptureOrArmSyntheticSpeech() {
        val generation = AtomicLong(2)
        var activity = 0
        var captured = 0
        var armed = 0
        val admitted =
            observeCurrentRtcOutput(Any(), 1, generation) {
                activity++
                captured++
                armed++
            }

        assertFalse(admitted)
        assertEquals(listOf(0, 0, 0), listOf(activity, captured, armed))
    }

    @Test
    fun currentOutputObservesAllThreeBoundariesExactlyOnce() {
        val generation = AtomicLong(2)
        var activity = 0
        var captured = 0
        var armed = 0

        assertTrue(
            observeCurrentRtcOutput(Any(), 2, generation) {
                activity++
                captured++
                armed++
            },
        )
        assertEquals(listOf(1, 1, 1), listOf(activity, captured, armed))
    }

    @Test
    fun retiringWhileCallbackWaitsCannotAdmitStaleOutputAfterGateRelease() {
        val gate = Any()
        val generation = AtomicLong(1)
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val updates = AtomicLong()
        var admitted = true
        val callback =
            Thread {
                started.countDown()
                admitted = observeCurrentRtcOutput(gate, 1, generation) { updates.incrementAndGet() }
                finished.countDown()
            }
        synchronized(gate) {
            callback.start()
            assertTrue(started.await(2, TimeUnit.SECONDS))
            generation.incrementAndGet()
        }

        assertTrue(finished.await(2, TimeUnit.SECONDS))
        callback.join(2_000)
        assertFalse(callback.isAlive)
        assertFalse(admitted)
        assertEquals(0L, updates.get())
    }

    @Test
    fun observerFailurePropagatesAndReleasesOwnershipGate() {
        val gate = Any()
        val generation = AtomicLong(1)
        val failure = IllegalStateException("fixture observation failed")

        assertTrue(runCatching { observeCurrentRtcOutput(gate, 1, generation) { throw failure } }.exceptionOrNull() === failure)
        synchronized(gate) { generation.incrementAndGet() }
        assertFalse(observeCurrentRtcOutput(gate, 1, generation) { error("Retired output admitted") })
        assertTrue(observeCurrentRtcOutput(gate, 2, generation) {})
    }
}
