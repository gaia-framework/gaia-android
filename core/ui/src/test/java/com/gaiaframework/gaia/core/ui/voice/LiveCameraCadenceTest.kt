package com.gaiaframework.gaia.core.ui.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveCameraCadenceTest {
    @Test
    fun streamKeepsTheRequestedCadenceThroughAlternatingRounding() {
        for (fps in listOf(15, 30, 60)) {
            val cadence = LiveCameraCadence()
            val offered =
                (0 until 600).count { frame ->
                    val now = 1_000_000L + frame * 1_000L / 60 * 1_000
                    cadence.ready(now).also { if (it) cadence.accept(now, fps) }
                }
            assertEquals(fps * 10, offered)
        }
    }

    @Test
    fun noBurstAfterAPauseAndLegacyJpegKeepsOneSecondCap() {
        val cadence = LiveCameraCadence()
        cadence.accept(1_000_000, 60)
        cadence.accept(8_000_000, 30)
        assertFalse(cadence.ready(8_001_000))
        cadence.accept(9_000_000, 1)
        assertFalse(cadence.ready(9_999_999))
        assertTrue(cadence.ready(10_000_000))
    }
}
