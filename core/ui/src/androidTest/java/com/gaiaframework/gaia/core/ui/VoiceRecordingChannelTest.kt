package com.gaiaframework.gaia.core.ui

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gaiaframework.gaia.core.ui.voice.voiceRecordingChannelMixer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class VoiceRecordingChannelTest {
    @Test
    fun bothSpeakersReachBothOutputsAndOverlappingPeaksRemainBounded() {
        val processor = voiceRecordingChannelMixer()

        assertEquals(2, processor.configure(AudioProcessor.AudioFormat(24_000, 2, C.ENCODING_PCM_16BIT)).channelCount)
        processor.flush()

        val samples = shortArrayOf(0, 12_000, -12_000, 0, 32_767, 32_767, -32_768, -32_768)
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach { input.putShort(it) }
        input.flip()
        processor.queueInput(input)
        val output = processor.output.order(ByteOrder.nativeOrder()).asShortBuffer()
        val expected = shortArrayOf(6_000, 6_000, -6_000, -6_000, 32_767, 32_767, -32_768, -32_768)
        expected.forEach { assertEquals(it, output.get()) }

        assertFalse(output.hasRemaining())
        processor.reset()
    }

    @Test
    fun monoRecordingsNeedNoMixingOrAttenuation() {
        val processor = voiceRecordingChannelMixer()

        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(AudioProcessor.AudioFormat(24_000, 1, C.ENCODING_PCM_16BIT)))
        processor.flush()
        assertFalse(processor.isActive)
        processor.reset()
    }
}
