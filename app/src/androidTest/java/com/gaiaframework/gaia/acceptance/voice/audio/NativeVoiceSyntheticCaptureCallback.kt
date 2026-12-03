package com.gaiaframework.gaia

import android.media.AudioFormat
import io.livekit.android.audio.AudioBufferCallback
import java.nio.ByteBuffer

/** The opt-in fixture installs this callback before device creation and publication. */
internal class NativeVoiceSyntheticCaptureCallback(
    private val spoken: NativeVoiceSpokenInterruption,
    private val isCurrent: () -> Boolean,
) : AudioBufferCallback {
    override fun onBuffer(
        buffer: ByteBuffer,
        audioFormat: Int,
        channelCount: Int,
        sampleRate: Int,
        bytesRead: Int,
        captureTimeNs: Long,
    ): Long {
        check(audioFormat == AudioFormat.ENCODING_PCM_16BIT)
        require(bytesRead in 0..buffer.capacity())

        if (isCurrent()) {
            spoken.captureRtc(buffer, bytesRead, sampleRate, channelCount)
        } else {
            val retired = buffer.duplicate()

            for (index in 0 until bytesRead) retired.put(index, 0)
        }

        return captureTimeNs
    }
}

/** Applies only to an explicitly requested synthetic diagnostic; normal capture options are identical. */
internal fun syntheticCaptureOptions(
    original: io.livekit.android.room.track.LocalAudioTrackOptions,
    bypass: Boolean,
): io.livekit.android.room.track.LocalAudioTrackOptions =
    if (bypass) {
        original.copy(
            noiseSuppression = false,
            echoCancellation = false,
            autoGainControl = false,
            highPassFilter = false,
            typingNoiseDetection = false,
        )
    } else {
        original
    }
