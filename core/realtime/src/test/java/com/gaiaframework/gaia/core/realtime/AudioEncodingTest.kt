package com.gaiaframework.gaia.core.realtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioEncodingTest {
    @Test
    fun `pcm level reports silence and signal`() {
        assertEquals(0f, pcm16Level(ByteArray(8), 8))

        val signal = byteArrayOf(0xff.toByte(), 0x7f, 0xff.toByte(), 0x7f)
        assertTrue(pcm16Level(signal, signal.size) > 0.99f)
    }

    @Test
    fun `wav header describes mono 24khz pcm`() {
        val header = pcm16WavHeader(480)
        val littleEndian = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)

        assertEquals("RIFF", header.copyOfRange(0, 4).toString(Charsets.US_ASCII))
        assertEquals("WAVE", header.copyOfRange(8, 12).toString(Charsets.US_ASCII))
        assertEquals(24_000, littleEndian.getInt(24))
        assertEquals(16, littleEndian.getShort(34).toInt())
        assertEquals(480, littleEndian.getInt(40))
    }
}
