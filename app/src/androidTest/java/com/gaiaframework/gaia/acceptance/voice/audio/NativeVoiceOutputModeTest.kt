package com.gaiaframework.gaia

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.pow

/** Opt-in local output comparison, without capture, provider traffic or changes to system volume. */
@RunWith(AndroidJUnit4::class)
class NativeVoiceOutputModeTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun compareCallAndMediaOutput() =
        runBlocking {
            assumeTrue(InstrumentationRegistry.getArguments().getString("nativeAudioOutputModes") == "true")
            assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext
            val label = mutableStateOf("Preparing call output, then media output")

            compose.setContent { Text(label.value) }

            val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

            check(manager.mode == AudioManager.MODE_NORMAL) { "End active calls before the local output comparison." }

            val initialMode = manager.mode
            val input = context.cacheDir.resolve("native-output-mode-input.wav")
            val bytes = readSpeech(input)

            try {
                val speaker = manager.availableCommunicationDevices.first { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                val gains = outputModes.map { streamGainDb(manager, it) }
                val targetDb = gains.min()
                outputModes.forEachIndexed { index, output ->
                    val volume = 10.0.pow((targetDb - gains[index]) / 20.0).toFloat()

                    assertTrue(volume > 0f && volume <= 1f)
                    instrumentation.runOnMainSync { label.value = "${output.label}: same local speech on loudspeaker" }
                    stage("${output.label} gainDb=${gains[index]} attenuation=$volume")
                    play(manager, speaker, output, bytes, volume)
                    delay(1_200)
                }
                stage("complete_listening_required_gain_is_not_acoustically_calibrated")
            } finally {
                manager.clearCommunicationDevice()
                manager.mode = initialMode
                input.delete()
                bytes.fill(0)
            }
        }

    private fun readSpeech(file: File): ByteArray {
        val wave = file.readBytes()

        try {
            require(wave.size == 44 + RATE * SECONDS * 2) { "Expected six seconds of mono 48-kHz speech." }
            require(String(wave, 0, 4) == "RIFF" && String(wave, 8, 4) == "WAVE" && String(wave, 36, 4) == "data")

            val header = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN)

            require(header.getShort(20).toInt() == 1 && header.getShort(22).toInt() == 1)
            require(header.getInt(24) == RATE && header.getShort(34).toInt() == 16)

            return wave.copyOfRange(44, wave.size)
        } finally {
            wave.fill(0)
        }
    }

    private fun streamGainDb(
        manager: AudioManager,
        output: OutputMode,
    ): Float {
        check(!manager.isStreamMute(output.stream)) { "Unmute the phone output before comparing audio modes." }

        val gain =
            manager.getStreamVolumeDb(
                output.stream,
                manager.getStreamVolume(output.stream),
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            )
        check(gain.isFinite()) { "Phone volume must be audible before comparing audio modes." }

        return gain
    }

    private suspend fun play(
        manager: AudioManager,
        speaker: AudioDeviceInfo,
        output: OutputMode,
        bytes: ByteArray,
        volume: Float,
    ) {
        val attributes =
            AudioAttributes
                .Builder()
                .setUsage(output.usage)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        val interrupted = AtomicBoolean()
        val focus =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener { if (it < 0) interrupted.set(true) }
                .build()
        check(manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

        var track: AudioTrack? = null

        try {
            manager.mode = output.mode
            if (output.mode == AudioManager.MODE_IN_COMMUNICATION) {
                check(manager.setCommunicationDevice(speaker)) { "Cannot select the phone loudspeaker." }
            } else {
                manager.clearCommunicationDevice()
            }

            val current = createTrack(attributes, bytes.size)
            track = current

            check(current.setPreferredDevice(speaker)) { "Cannot select the playback loudspeaker." }
            assertEquals(bytes.size, current.write(bytes, 0, bytes.size, AudioTrack.WRITE_BLOCKING))
            assertEquals(AudioTrack.STATE_INITIALIZED, current.state)
            assertEquals(AudioTrack.SUCCESS, current.setVolume(volume))
            current.play()
            withTimeout(12_000) {
                while (current.playbackHeadPosition < RATE * SECONDS) {
                    check(!interrupted.get()) { "Audio focus changed during the comparison." }
                    delay(20)
                }
            }

            assertEquals(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, current.routedDevice?.type)
            assertEquals(RATE * SECONDS, current.playbackHeadPosition)
            stage("${output.label}_complete samples=${current.playbackHeadPosition} rate=${current.sampleRate}")
        } finally {
            track?.runCatching { stop() }
            track?.release()
            manager.clearCommunicationDevice()
            manager.mode = AudioManager.MODE_NORMAL
            manager.abandonAudioFocusRequest(focus)
        }
    }

    private fun createTrack(
        attributes: AudioAttributes,
        bytes: Int,
    ): AudioTrack =
        AudioTrack
            .Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat
                    .Builder()
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            ).setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

    private fun stage(value: String) {
        InstrumentationRegistry.getInstrumentation().sendStatus(
            0,
            Bundle().apply { putString("stream", "AUDIO_OUTPUT_MODE $value\n") },
        )
    }

    private data class OutputMode(
        val label: String,
        val mode: Int,
        val usage: Int,
        val stream: Int,
    )

    private companion object {
        const val RATE = 48_000
        const val SECONDS = 6
        val outputModes =
            listOf(
                OutputMode(
                    "CALL_FIRST",
                    AudioManager.MODE_IN_COMMUNICATION,
                    AudioAttributes.USAGE_VOICE_COMMUNICATION,
                    AudioManager.STREAM_VOICE_CALL,
                ),
                OutputMode("MEDIA_SECOND", AudioManager.MODE_NORMAL, AudioAttributes.USAGE_MEDIA, AudioManager.STREAM_MUSIC),
            )
    }
}
