package com.gaiaframework.gaia.feature.chats

internal fun ChatsUiState.allowedReasoningEfforts(): List<String> {
    val assistantId = selectedAssistantId ?: conversations.firstOrNull { it.id == selectedConversationId }?.assistantId
    val model = if (assistantId == null) selectedModel else assistants.firstOrNull { it.id == assistantId }?.model
    return imageCatalog.chatModels
        .firstOrNull { it.id == model }
        ?.supportedReasoningEfforts
        .orEmpty()
}

internal fun reduceReasoningSelection(
    state: ChatsUiState,
    value: String?,
): ChatReduction =
    ChatReduction(
        if (value == null ||
            value in state.allowedReasoningEfforts()
        ) {
            state.copy(reasoningEffort = value, reasoningEffortOverridden = true, configurationEdited = true)
        } else {
            state
        },
    )
