package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.VideoUnderstandingCapabilities
import com.gaiaframework.gaia.core.model.VideoUnderstandingRequest

data class MediaReviewDraft(
    val mode: String = "auto",
    val start: String = "",
    val end: String = "",
)

internal val ChatsUiState.videoCapabilities: VideoUnderstandingCapabilities?
    get() = imageCatalog.chatModels.firstOrNull { it.id == selectedModel && "video" in it.inputModalities }?.videoUnderstanding

internal val ChatsUiState.draftVideoCount: Int
    get() = attachments.count { it.mimeType == "video/mp4" }

internal val ChatsUiState.reviewIssue: String?
    get() =
        when {
            videoReview.mode == "auto" -> null
            draftVideoCount != 1 -> "Attach exactly one MP4 for this review."
            videoCapabilities?.reviewModes?.contains(videoReview.mode) != true -> "This model does not support this video review."
            videoReview.mode == "range" -> videoReview.rangeIssue()
            else -> null
        }

private val decimalSeconds = Regex("""(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)""")

internal fun String.seconds(): Double? =
    trim()
        .takeIf { decimalSeconds.matches(it) }
        ?.replace(',', '.')
        ?.toDoubleOrNull()
        ?.takeIf { it.isFinite() }

internal fun MediaReviewDraft.rangeIssue(durationUs: Long? = null): String? {
    val from = start.seconds()
    val to = end.seconds()
    return when {
        from == null || to == null -> "Enter nonnegative start and end times in seconds."
        to <= from -> "End time must be after the start time."
        to > 86_400 -> "End time cannot exceed 86,400 seconds."
        durationUs != null && to > durationUs / 1_000_000.0 -> "End time exceeds the clip duration."
        else -> null
    }
}

internal fun ChatsUiState.configureVideo(action: ChatsAction.ConfigureVideo): ChatsUiState {
    val options = videoCapabilities
    val execution = action.execution
    val allowed = options?.allowedExecutionModes.orEmpty()
    val choices =
        if (allowed.size > 1 && execution != null && execution in allowed) {
            videoExecutionByModel + (selectedModel to execution)
        } else {
            videoExecutionByModel - selectedModel
        }
    return copy(videoExecutionByModel = choices, videoReview = action.review ?: videoReview)
}

private val ChatsUiState.preferredVideoExecution: String?
    get() {
        val modes = videoCapabilities?.allowedExecutionModes ?: return null
        return videoExecutionByModel[selectedModel]?.takeIf { modes.size > 1 && it in modes }
    }

internal val ChatsUiState.chosenVideoExecution: String?
    get() = preferredVideoExecution ?: videoCapabilities?.defaultExecutionMode

internal fun ChatsUiState.videoRequest(): VideoUnderstandingRequest? {
    val execution = chosenVideoExecution ?: return null
    if (draftVideoCount == 0) {
        // The server can recall videos outside the loaded page. Keep an explicit choice on follow-ups.
        val hasVideo = messages.any { it.role == "user" && it.content.any { item -> item.type == "video" } }
        if (!hasVideo && preferredVideoExecution == null) return null
        return VideoUnderstandingRequest(execution, "auto")
    }
    val mode = videoReview.mode
    require(reviewIssue == null) { reviewIssue.orEmpty() }
    return VideoUnderstandingRequest(
        execution = execution,
        review = mode,
        startSeconds = if (mode == "range") videoReview.start.seconds() else null,
        endSeconds = if (mode == "range") videoReview.end.seconds() else null,
    )
}
