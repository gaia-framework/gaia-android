package com.gaiaframework.gaia.core.network.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder

object VoiceAudioFrame {
    private const val HEADER_BYTES = 32
    private const val MAGIC = 0x56494147
    private const val MAXIMUM_PCM_BYTES = 4800
    private const val MAXIMUM_SEQUENCE = 0xffff_ffffL
    private const val MAXIMUM_SAFE_INTEGER = 9007199254740991L

    fun encode(
        sequence: Long,
        sampleOffset: Long,
        capturedAtMs: Double,
        pcm: ByteArray,
    ): ByteArray {
        require(sequence in 0..MAXIMUM_SEQUENCE)
        require(sampleOffset in 0..MAXIMUM_SAFE_INTEGER)
        require(capturedAtMs.isFinite() && capturedAtMs >= 0)
        require(pcm.isNotEmpty() && pcm.size <= MAXIMUM_PCM_BYTES && pcm.size % 2 == 0)

        return ByteBuffer
            .allocate(HEADER_BYTES + pcm.size)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(MAGIC)
            .put(1)
            .put(0)
            .putShort(HEADER_BYTES.toShort())
            .putInt(sequence.toInt())
            .putDouble(sampleOffset.toDouble())
            .putDouble(capturedAtMs)
            .putInt(pcm.size)
            .put(pcm)
            .array()
    }
}
