package com.gaiaframework.gaia.core.realtime.transcription

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.gaiaframework.gaia.core.domain.features.MAX_AUDIO_BYTES
import com.gaiaframework.gaia.core.domain.features.TranscriptionAudioInput
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.TranscriptionAudio
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

class AndroidTranscriptionAudioInput
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val voice: VoiceSessions,
    ) : TranscriptionAudioInput {
        @Volatile private var recording = false

        @Volatile private var recorder: AudioRecord? = null

        override suspend fun importAudio(
            reference: String,
            maximumBytes: Long,
        ): TranscriptionAudio =
            withContext(Dispatchers.IO) {
                val uri = Uri.parse(reference)
                require(uri.scheme == "content") { "Choose audio using the system file picker." }
                val limit = maximumBytes.coerceIn(1, MAX_AUDIO_BYTES)
                val resolver = context.contentResolver
                val name =
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: "audio.bin"
                val data = ByteArrayOutputStream()
                checkNotNull(resolver.openInputStream(uri)) { "The audio file could not be opened." }.use { stream ->
                    val buffer = ByteArray(16_384)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = stream.read(buffer)
                        if (count < 0) break
                        check(data.size().toLong() + count <= limit) { "The audio exceeds the upload limit." }
                        data.write(buffer, 0, count)
                    }
                }
                val bytes = data.toByteArray()
                TranscriptionAudio(name, resolver.getType(uri) ?: "application/octet-stream", bytes, audioDuration(bytes))
            }

        override fun microphone(): Flow<ByteArray> =
            flow {
                check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    "Allow microphone access to record audio."
                }
                check(voice.state.value.connection !in ACTIVE_VOICE_STATES) { "End the active voice call before using transcription." }
                check(!recording) { "The microphone is already in use." }
                recording = true
                try {
                    val input = createRecorder()
                    recorder = input
                    check(input.state == AudioRecord.STATE_INITIALIZED) { "The microphone is unavailable." }
                    input.startRecording()
                    readMicrophone(input) { emit(it) }
                } finally {
                    recording = false
                    runCatching { recorder?.stop() }
                    recorder?.release()
                    recorder = null
                }
            }.flowOn(Dispatchers.IO).buffer(0)

        private suspend fun readMicrophone(
            input: AudioRecord,
            emit: suspend (ByteArray) -> Unit,
        ) {
            val buffer = ByteArray(FRAME_BYTES)
            while (recording && currentCoroutineContext().isActive) {
                check(voice.state.value.connection !in ACTIVE_VOICE_STATES) { "A voice call started. Transcription input was stopped." }
                val count = input.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (!recording) break
                check(count > 0) { "The microphone stopped providing audio." }
                emit(buffer.copyOf(count))
            }
        }

        @android.annotation.SuppressLint("MissingPermission")
        private fun createRecorder(): AudioRecord =
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                AudioRecord
                    .getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    .coerceAtLeast(FRAME_BYTES * 4),
            )

        override fun replay(audio: TranscriptionAudio): Flow<ByteArray> = AudioFileReplay(audio).frames()

        override fun stop() {
            recording = false
            runCatching { recorder?.stop() }
        }

        private companion object {
            const val SAMPLE_RATE = 24_000
            const val FRAME_BYTES = 4_800
            val ACTIVE_VOICE_STATES = setOf(VoiceConnectionState.CONNECTING, VoiceConnectionState.ACTIVE, VoiceConnectionState.INTERRUPTED)
        }
    }

private fun audioDuration(bytes: ByteArray): Double? =
    runCatching {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(MemoryAudioSource(bytes))
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDoubleOrNull()?.div(1_000)
        } finally {
            reader.release()
        }
    }.getOrNull()
