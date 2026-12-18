package com.gaiaframework.gaia.core.realtime

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import com.gaiaframework.gaia.core.realtime.live.LiveAudioPlayback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.WebSocket
import okio.ByteString.Companion.toByteString
import kotlin.math.sqrt

internal class RealtimeAudioController(
    context: Context,
    private val scope: CoroutineScope,
    private val onInterruptionChanged: (Boolean) -> Unit,
    private val onLevelsChanged: (input: Float, output: Float) -> Unit,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var captureJob: Job? = null
    private var recorder: AudioRecord? = null
    private val output = LiveAudioPlayback(scope, { playbackFailed() }, realtime = true) { onLevelsChanged(-1f, it) }
    val playout =
        RealtimePlayout(scope, output::position, {
            output.clear()
            onLevelsChanged(-1f, 0f)
        })

    private fun playbackFailed() {
        playout.interrupt()
        onInterruptionChanged(true)
    }

    val active: Boolean
        get() = recorder != null

    @SuppressLint("MissingPermission")
    fun start(
        webSocket: WebSocket,
        muted: () -> Boolean,
    ): Boolean {
        if (audioManager.requestAudioFocus(focusRequest) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        val inputSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        recorder =
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                inputSize.coerceAtLeast(BUFFER_BYTES),
            ).apply { startRecording() }
        playout.reset()
        output.start()
        captureJob = scope.launch { capture(webSocket, muted) }
        audioManager.registerAudioDeviceCallback(deviceCallback, null)
        return true
    }

    fun stop() {
        playout.reset()
        captureJob?.cancel()
        captureJob = null
        recorder?.runCatching { stop() }
        recorder?.release()
        recorder = null
        output.clear()
        audioManager.abandonAudioFocusRequest(focusRequest)
        audioManager.mode = AudioManager.MODE_NORMAL
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        onLevelsChanged(0f, 0f)
    }

    fun play(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        if (!playout.audio { active && bytes.size % 2 == 0 && output.tryPlay(bytes) }) {
            bytes.fill(0)
            onInterruptionChanged(true)
        }
    }

    private suspend fun capture(
        webSocket: WebSocket,
        muted: () -> Boolean,
    ) {
        val buffer = ByteArray(BUFFER_BYTES)
        while (currentCoroutineContext().isActive) {
            val count = recorder?.read(buffer, 0, buffer.size) ?: break
            if (count > 0) {
                val isMuted = muted()
                onLevelsChanged(if (isMuted) 0f else pcm16Level(buffer, count), -1f)
                val bytes = if (isMuted) ByteArray(count).toByteString() else buffer.toByteString(0, count)
                webSocket.send(bytes)
            }
        }
    }

    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest
            .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build())
            .setOnAudioFocusChangeListener { change ->
                if (change <= 0) playout.interrupt()
                onInterruptionChanged(change <= 0)
            }.build()
    }

    private val deviceCallback =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                onInterruptionChanged(false)
            }
        }

    private companion object {
        const val SAMPLE_RATE = 24_000
        const val BUFFER_BYTES = 2_400
    }
}

internal fun pcm16Level(
    bytes: ByteArray,
    count: Int,
): Float {
    val sampleCount = count.coerceAtMost(bytes.size) / 2
    if (sampleCount == 0) return 0f
    var sumSquares = 0.0
    repeat(sampleCount) { index ->
        val offset = index * 2
        val sample = ((bytes[offset + 1].toInt() shl 8) or (bytes[offset].toInt() and 0xff)).toShort().toDouble()
        sumSquares += sample * sample
    }
    return (sqrt(sumSquares / sampleCount) / Short.MAX_VALUE).toFloat().coerceIn(0f, 1f)
}
