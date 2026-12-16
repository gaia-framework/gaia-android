package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.model.VoiceInputImage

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
            if (action.text.isNotBlank() || action.images.isNotEmpty()) {
                sendInput(action.text.trim(), action.images)
            }
        VoiceControlAction.End -> stop()
    }
}
