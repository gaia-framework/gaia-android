package com.gaiaframework.gaia.core.realtime.live

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import com.gaiaframework.gaia.core.realtime.pcm16Level
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

internal class LiveCommunicationsCapture(
    private val scope: CoroutineScope,
    private val onCapture: suspend (ByteArray) -> Boolean,
    private val onFailure: (String) -> Unit,
    private val onLevel: (Float) -> Unit,
) {
    private var recorder: AudioRecord? = null
    private var echo: AcousticEchoCanceler? = null
    private var noise: NoiseSuppressor? = null
    private var capture: Job? = null
    private val generation = AtomicLong()
    private val muteGeneration = AtomicLong()

    @Volatile private var muted = false

    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)

        check(minimum > 0) { "PCM24 microphone capture is unavailable." }

        val input =
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimum, CHUNK_BYTES * 2),
            )
        recorder = input
        check(input.state == AudioRecord.STATE_INITIALIZED) { "Microphone initialization failed." }

        if (AcousticEchoCanceler.isAvailable()) echo = AcousticEchoCanceler.create(input.audioSessionId)?.apply { enabled = true }
        if (NoiseSuppressor.isAvailable()) noise = NoiseSuppressor.create(input.audioSessionId)?.apply { enabled = true }
        input.startRecording()

        val expected = generation.get()
        capture =
            scope.launch(Dispatchers.IO) {
                val buffer = ByteArray(CHUNK_BYTES)

                try {
                    runCatching {
                        while (isActive && expected == generation.get()) read(input, buffer, expected)
                    }.onFailure {
                        if (it is CancellationException) throw it
                        if (expected == generation.get()) onFailure(captureFailure(it))
                    }
                } finally {
                    buffer.fill(0)
                }
            }
    }

    private suspend fun read(
        input: AudioRecord,
        buffer: ByteArray,
        expected: Long,
    ) {
        val captureMute = muteGeneration.get()
        val count = input.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)

        if (expected != generation.get()) return

        check(count > 0 && count % 2 == 0) { "Microphone returned invalid PCM." }

        val suppress = muted || captureMute != muteGeneration.get()
        val pcm = if (suppress) ByteArray(count) else buffer.copyOf(count)
        onLevel(if (suppress) 0f else pcm16Level(pcm, count))

        if (!onCapture(pcm)) throw MicrophoneSendFailure()
    }

    fun setMuted(value: Boolean) {
        muted = value
        muteGeneration.incrementAndGet()
    }

    fun stop() {
        generation.incrementAndGet()
        capture?.cancel()
        capture = null
        recorder?.let { input ->
            runCatching { input.stop() }
            runCatching { input.release() }
        }
        recorder = null
        echo?.release()
        echo = null
        noise?.release()
        noise = null
    }

    private fun captureFailure(error: Throwable): String =
        if (error is MicrophoneSendFailure) {
            "Voice connection could not keep up with the microphone."
        } else {
            "Microphone capture failed."
        }

    private class MicrophoneSendFailure : Exception()

    private companion object {
        const val RATE = 24_000
        const val CHUNK_BYTES = 1_920
    }
}
