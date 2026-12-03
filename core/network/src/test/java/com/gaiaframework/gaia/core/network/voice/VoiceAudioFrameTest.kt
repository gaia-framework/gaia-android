package com.gaiaframework.gaia.core.network.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VoiceAudioFrameTest {
    @Test
    fun matchesSharedTypeScriptAndCSharpFixture() {
        val frame = VoiceAudioFrame.encode(7, 960, 40.0, byteArrayOf(0, -128, -1, 127))

        assertEquals(
            "4741495601002000070000000000000000008e400000000000004440040000000080ff7f",
            frame.joinToString("") { "%02x".format(it) },
        )
    }

    @Test
    fun rejectsIncompleteSamplesAndInvalidHeaderValues() {
        assertThrows(IllegalArgumentException::class.java) { VoiceAudioFrame.encode(0, 0, 0.0, ByteArray(3)) }
        assertThrows(IllegalArgumentException::class.java) { VoiceAudioFrame.encode(0, -1, 0.0, ByteArray(2)) }
        assertThrows(IllegalArgumentException::class.java) { VoiceAudioFrame.encode(0, 0, Double.NaN, ByteArray(2)) }
    }
}
