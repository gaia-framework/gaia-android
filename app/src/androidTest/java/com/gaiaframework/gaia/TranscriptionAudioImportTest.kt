package com.gaiaframework.gaia

import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.realtime.transcription.AndroidTranscriptionAudioInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.PI
import kotlin.math.sin

/** Real Android import, WAV extraction, stereo downmix and Media3 resampling. No microphone or playback. */
class TranscriptionAudioImportTest {
    @Test fun importedStereoWavIsReplayedAsBoundedPcm24kMono() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val file = File(context.filesDir, "speech/parity-${UUID.randomUUID()}.wav")
            check(file.parentFile?.mkdirs() == true || file.parentFile?.isDirectory == true)
            try {
                val bytes = stereoWav()
                file.writeBytes(bytes)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                val input = AndroidTranscriptionAudioInput(context, NoVoiceCapture())
                val imported = input.importAudio(uri.toString(), bytes.size.toLong())
                assertEquals(bytes.size, imported.byteCount)
                val frames = input.replay(imported).toList()
                assertTrue(frames.isNotEmpty())
                assertTrue(frames.all { it.size in 2..4_800 && it.size % 2 == 0 })
                assertTrue("Expected one second of 24 kHz mono PCM", frames.sumOf { it.size } in 47_000..49_000)
                assertTrue(frames.any { frame -> frame.any { it != 0.toByte() } })
                assertEquals(
                    1,
                    input
                        .replay(imported)
                        .take(1)
                        .toList()
                        .size,
                )
                assertEquals(
                    1,
                    input
                        .replay(imported)
                        .take(1)
                        .toList()
                        .size,
                )
                assertTrue(runCatching { input.importAudio(uri.toString(), 16) }.isFailure)
            } finally {
                file.delete()
            }
        }
}

private fun stereoWav(): ByteArray {
    val sampleRate = 44_100
    val size = sampleRate * 4
    return ByteBuffer
        .allocate(44 + size)
        .order(ByteOrder.LITTLE_ENDIAN)
        .apply {
            put("RIFF".toByteArray())
            putInt(size + 36)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(2)
            putInt(sampleRate)
            putInt(sampleRate * 4)
            putShort(4)
            putShort(16)
            put("data".toByteArray())
            putInt(size)
            repeat(sampleRate) { index ->
                val sample = (sin(2 * PI * 440 * index / sampleRate) * 1_500).toInt().toShort()
                putShort(sample)
                putShort(sample)
            }
        }.array()
}

private class NoVoiceCapture : VoiceSessions {
    override val state = MutableStateFlow(VoiceSessionState())

    override fun start(configuration: VoiceSessionConfiguration): Unit = error("Unexpected voice capture")

    override fun setMuted(muted: Boolean): Unit = error("Unexpected voice control")

    override fun setOutputMuted(muted: Boolean): Unit = error("Unexpected voice control")

    override fun setRecording(enabled: Boolean): Unit = error("Unexpected voice recording")

    override suspend fun sendText(text: String): Unit = error("Unexpected voice input")

    override fun stop(): Unit = error("Unexpected voice control")

    override suspend fun exportTranslationAudio(): MediaExport = error("Unexpected voice export")
}
