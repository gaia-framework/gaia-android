package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.LiveTranscriptEvent
import com.gaiaframework.gaia.core.model.TranscriptionAudio
import com.gaiaframework.gaia.core.model.TranscriptionCapabilities
import com.gaiaframework.gaia.core.model.TranscriptionOptions
import com.gaiaframework.gaia.core.model.TranscriptionResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

interface TranscriptionRepository {
    suspend fun capabilities(): TranscriptionCapabilities

    fun transcribe(
        audio: TranscriptionAudio,
        options: TranscriptionOptions,
        stream: Boolean,
    ): Flow<TranscriptionResult>
}

interface TranscriptionAudioInput {
    suspend fun importAudio(
        reference: String,
        maximumBytes: Long,
    ): TranscriptionAudio

    fun microphone(): Flow<ByteArray>

    fun replay(audio: TranscriptionAudio): Flow<ByteArray>

    fun stop()
}

fun interface LiveTranscriptionFactory {
    suspend fun connect(scope: CoroutineScope): LiveTranscriptionConnection
}

interface LiveTranscriptionConnection {
    val events: Flow<LiveTranscriptEvent>

    suspend fun configure(options: TranscriptionOptions)

    suspend fun audio(bytes: ByteArray)

    fun commit()

    fun finalizeInput()

    fun cancel()

    fun close()
}
