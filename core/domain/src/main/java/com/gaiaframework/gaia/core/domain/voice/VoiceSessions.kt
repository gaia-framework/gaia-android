package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.VoiceClipUpdate
import com.gaiaframework.gaia.core.model.VoiceInputImage
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

interface VoiceSessions {
    /** Only a signed-in shell with visible call controls can retain a call across in-app navigation. */
    val navigation: VoiceNavigation?
        get() = null

    val state: StateFlow<VoiceSessionState>
    val clipUpdates: Flow<VoiceClipUpdate>
        get() = emptyFlow()

    fun start(configuration: VoiceSessionConfiguration)

    fun setMuted(muted: Boolean)

    fun setOutputMuted(muted: Boolean)

    fun setRecording(enabled: Boolean)

    fun decideTracking(
        requestId: String,
        approve: Boolean,
    ) = Unit

    suspend fun sendText(text: String)

    suspend fun sendInput(
        text: String,
        images: List<VoiceInputImage>,
        mediaIds: List<String> = emptyList(),
    ) {
        require(images.isEmpty() && mediaIds.isEmpty()) { "Image input is unavailable in this voice connection." }
        sendText(text)
    }

    fun offerVideo(frame: VoiceControlAction.VideoFrame) = Unit

    fun stop()

    suspend fun exportTranslationAudio(): MediaExport
}

class VoiceNavigation {
    var minimizedControlsAvailable: Boolean = false

    fun retain(state: VoiceSessionState): Boolean =
        minimizedControlsAvailable && state.mode != com.gaiaframework.gaia.core.model.VoiceSessionMode.Translation
}
