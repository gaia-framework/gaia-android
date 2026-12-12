package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.AudioUnderstandingRequest

internal val ChatsUiState.recordingLimitSeconds: Int?
    get() = listOfNotNull(inputLimits?.maxAudioRecordingSeconds, inputLimits?.maxAudioDurationSeconds).minOrNull()

internal val ChatsUiState.audioClips: List<ChatImageAttachment>
    get() = attachments.filter { it.mimeType.startsWith("audio/") }

internal val ChatsUiState.audioSegmentSeconds: Int?
    get() = inputLimits?.audioSegmentSeconds?.takeIf { acceptsInput("audio") }

internal val ChatsUiState.audioReviewIssue: String?
    get() {
        if (audioReview.mode == "auto") return null
        val clip = audioClips.singleOrNull() ?: return "Attach exactly one audio clip to review a time range."
        if (audioSegmentSeconds == null) return "This model does not support audio ranges. Clear the range or change models."
        return audioReview.rangeIssue(clip.audioDurationUs)
    }

internal fun ChatsUiState.audioRequest(): AudioUnderstandingRequest? {
    if (audioReview.mode != "range") return null
    require(audioReviewIssue == null) { audioReviewIssue.orEmpty() }
    return AudioUnderstandingRequest(checkNotNull(audioReview.start.seconds()), checkNotNull(audioReview.end.seconds()))
}

internal val ChatsUiState.supportsFastMode: Boolean
    get() = imageCatalog.chatModels.any { it.id == selectedModel && it.supportsFastMode }

internal val ChatsUiState.fastModeEnabled: Boolean
    get() = supportsFastMode && selectedModel in fastModels

internal fun ChatsUiState.setFastMode(enabled: Boolean): ChatsUiState {
    if (isSending) return this
    val selected = if (enabled && supportsFastMode) fastModels + selectedModel else fastModels - selectedModel
    return copy(fastModels = selected)
}
