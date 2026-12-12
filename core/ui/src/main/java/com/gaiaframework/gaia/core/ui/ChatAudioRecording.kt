package com.gaiaframework.gaia.core.ui

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

internal const val CHAT_RECORDING_MAX_DURATION_MS = 20 * 60 * 1000
private const val RECORDING_MAX_BYTES = 16L * 1024 * 1024

/** Keep only an open file descriptor. Closing it also destroys a canceled or interrupted recording. */
internal class ChatAudioRecording(
    private val recorder: MediaRecorder,
    private val output: RandomAccessFile,
    val startedAt: Long = SystemClock.elapsedRealtime(),
    val limitMs: Int = CHAT_RECORDING_MAX_DURATION_MS,
) : Closeable {
    @Volatile private var closed = false

    @Volatile private var automaticallyStopped = false

    fun finish(): PickedAudio {
        check(!closed)
        closed = true
        return output.use { file ->
            try {
                if (!automaticallyStopped) recorder.stop()
            } finally {
                recorder.release()
            }
            val length = file.length()
            check(length in 1..CHAT_AUDIO_MAX_BYTES.toLong())
            file.seek(0L)
            val bytes = ByteArray(length.toInt())
            file.readFully(bytes)
            PickedAudio("Recording.m4a", "audio/mp4", bytes)
        }
    }

    private fun handleLimit(
        event: Int,
        onLimit: () -> Unit,
    ) {
        if (closed) return
        when (event) {
            MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED, MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED -> {
                automaticallyStopped = true
                onLimit()
            }
            MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_APPROACHING -> onLimit()
        }
    }

    override fun close() {
        if (!closed) {
            closed = true
            try {
                recorder.release()
            } finally {
                output.close()
            }
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        fun start(
            context: Context,
            maxDurationSeconds: Int?,
            onLimit: () -> Unit,
            onFailure: () -> Unit,
        ): ChatAudioRecording {
            val file = File.createTempFile("recording-", ".m4a", context.cacheDir)
            val output = RandomAccessFile(file, "rw")
            if (!file.delete()) {
                output.close()
                throw java.io.IOException("Could not secure the audio recording.")
            }
            var recorder: MediaRecorder? = null
            var started = false
            try {
                recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
                val limit = (maxDurationSeconds ?: Int.MAX_VALUE).coerceIn(1, CHAT_RECORDING_MAX_DURATION_MS / 1000)
                val capture = ChatAudioRecording(recorder, output, limitMs = limit * 1000)
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioSamplingRate(44100)
                recorder.setAudioEncodingBitRate(96000)
                recorder.setOutputFile(output.fd)
                recorder.setMaxDuration(capture.limitMs)
                recorder.setMaxFileSize(RECORDING_MAX_BYTES)
                recorder.setOnInfoListener { _, what, _ -> capture.handleLimit(what, onLimit) }
                recorder.setOnErrorListener { _, _, _ -> if (!capture.closed) onFailure() }
                recorder.prepare()
                recorder.start()
                started = true
                return capture
            } finally {
                if (!started) {
                    try {
                        recorder?.release()
                    } finally {
                        output.close()
                    }
                }
            }
        }
    }
}
