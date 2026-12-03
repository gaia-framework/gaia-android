package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.model.VoiceCallPage
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceRecording
import com.gaiaframework.gaia.core.model.VoiceSessionSnapshot

interface VoiceRepository {
    suspend fun entryReplay(
        sessionId: String,
        entryId: String,
    ): com.gaiaframework.gaia.core.model.VoiceEntryReplay = error("Original message replay is unavailable.")

    suspend fun sessions(
        conversationId: String,
        before: String? = null,
    ): VoiceCallPage = VoiceCallPage()

    suspend fun models(): List<VoiceModel>

    suspend fun session(id: String): VoiceSessionSnapshot

    suspend fun recordings(sessionId: String): List<VoiceRecording>

    suspend fun exportRecordings(
        sessionId: String,
        kind: String,
        destination: String,
    ): Unit = error("Recording export is unavailable.")

    suspend fun uploadImage(
        sessionId: String,
        dataUrl: String,
    ): String = error("Voice image uploads are unavailable.")
}
