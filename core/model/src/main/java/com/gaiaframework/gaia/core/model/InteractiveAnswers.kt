package com.gaiaframework.gaia.core.model

enum class InteractiveMode(
    val label: String,
) {
    Off("Off"),
    OnRequest("On request"),
    Automatic("Automatic"),
}

object PresentationTool {
    const val FUNCTION = "present_ui"
    const val GROUP = "interactiveAnswers"

    fun reserved(name: String) = name.trim() in setOf(FUNCTION, GROUP)

    fun completed(item: RunContent): Boolean =
        item.type == "tool_invocation" && item.toolId == GROUP && item.functionName == FUNCTION && item.status == "completed"
}

data class AnswerKey(
    val conversationId: String,
    val messageId: String,
    val invocationId: String,
) {
    init {
        require(listOf(conversationId, messageId, invocationId).all { it.isNotBlank() && it != "." && it != ".." })
    }
}

data class AnswerSelections(
    val revision: Long,
    val values: Map<String, String>,
)

data class PendingReview(
    val conversationId: String,
    val runId: String,
    val title: String,
)

data class PendingReviews(
    val items: List<PendingReview>,
    val nextCursor: String?,
    val partial: Boolean,
)
