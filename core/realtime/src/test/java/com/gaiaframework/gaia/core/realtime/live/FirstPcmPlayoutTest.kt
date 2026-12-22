package com.gaiaframework.gaia.core.realtime.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FirstPcmPlayoutTest {
    @Test
    fun firstNonzeroSampleMustActuallyCrossThePlaybackHead() {
        var now = 10L
        val marker = FirstPcmPlayout { now }
        marker.queued(ByteArray(6), 0)
        assertNull(marker.observe(3))
        now += 8
        marker.queued(byteArrayOf(0, 0, 0, 1, 0, 0), 3)
        assertNull(marker.observe(4))
        now += 16
        assertEquals(24L, marker.observe(5))
        now += 10
        marker.queued(byteArrayOf(1, 0), 6)
        assertEquals(24L, marker.observe(7))
    }

    @Test
    fun interruptionBeforeAudiblePlaybackClearsUndeliveredSamples() {
        var now = 15L
        val marker = FirstPcmPlayout { now }
        marker.queued(byteArrayOf(1, 0), 0)
        marker.clearPending()
        now += 80
        assertNull(marker.observe(1))
        marker.queued(byteArrayOf(1, 0), 1)
        now += 5
        assertEquals(5L, marker.observe(2))
    }
}
