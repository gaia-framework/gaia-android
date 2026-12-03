package com.gaiaframework.gaia.core.realtime.transcription

import android.media.AudioFormat
import android.media.MediaFormat
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

@androidx.annotation.OptIn(UnstableApi::class)
internal class TranscriptionPcmNormalizer {
    private val sonic = SonicAudioProcessor()
    private var channels = 0
    private var configured = false

    fun configure(format: MediaFormat) {
        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        check(channels in 1..8) { "This audio channel layout is unsupported." }
        val encoding =
            if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }
        check(encoding == AudioFormat.ENCODING_PCM_16BIT) { "This audio decoder does not provide supported PCM audio." }
        sonic.setOutputSampleRateHz(24_000)
        sonic.configure(AudioProcessor.AudioFormat(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), 1, C.ENCODING_PCM_16BIT))
        sonic.flush(AudioProcessor.StreamMetadata.DEFAULT)
        configured = true
    }

    fun process(buffer: ByteBuffer): List<ByteArray> {
        check(configured) { "The audio decoder did not describe its output format." }
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        val mono = ByteBuffer.allocateDirect(buffer.remaining() / channels).order(ByteOrder.nativeOrder())
        while (buffer.remaining() >= channels * 2) {
            var sum = 0
            repeat(channels) { sum += buffer.short }
            mono.putShort((sum / channels).toShort())
        }
        mono.flip()
        if (!sonic.isActive) return chunks(mono)
        sonic.queueInput(mono)
        return chunks(sonic.output)
    }

    fun finish(): List<ByteArray> {
        if (!configured || !sonic.isActive) return emptyList()
        sonic.queueEndOfStream()
        val result = mutableListOf<ByteArray>()
        while (!sonic.isEnded) result += chunks(sonic.output)
        return result
    }

    fun close() {
        sonic.reset()
    }

    private fun chunks(buffer: ByteBuffer): List<ByteArray> =
        buildList {
            while (buffer.hasRemaining()) {
                val bytes = ByteArray(minOf(buffer.remaining(), 4_800))
                buffer.get(bytes)
                add(bytes)
            }
        }
}
