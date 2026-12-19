package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.model.VoiceInputImage
import com.gaiaframework.gaia.core.model.VoiceVideoFrame

sealed interface VoiceControlAction {
    data class Microphone(
        val muted: Boolean,
    ) : VoiceControlAction

    data class Output(
        val muted: Boolean,
    ) : VoiceControlAction

    data class Recording(
        val enabled: Boolean,
    ) : VoiceControlAction

    data class TrackingDecision(
        val requestId: String,
        val approve: Boolean,
    ) : VoiceControlAction

    data class Text(
        val text: String,
        val images: List<VoiceInputImage> = emptyList(),
    ) : VoiceControlAction {
        val hasContent: Boolean get() = text.isNotBlank() || images.isNotEmpty()
    }

    // Ephemeral. Do not give a frame a generated toString or put it into UI restoration state.
    class VideoFrame(
        val connection: Long,
        val frame: VoiceVideoFrame,
    ) : VoiceControlAction

    data object End : VoiceControlAction
}

suspend fun VoiceSessions.control(action: VoiceControlAction) {
    when (action) {
        is VoiceControlAction.Microphone -> setMuted(action.muted)
        is VoiceControlAction.Output -> setOutputMuted(action.muted)
        is VoiceControlAction.Recording -> setRecording(action.enabled)
        is VoiceControlAction.TrackingDecision -> decideTracking(action.requestId, action.approve)
        is VoiceControlAction.Text ->
            if (action.hasContent) {
                sendInput(action.text.trim(), action.images)
            }
        is VoiceControlAction.VideoFrame -> offerVideo(action)
        VoiceControlAction.End -> stop()
    }
}
