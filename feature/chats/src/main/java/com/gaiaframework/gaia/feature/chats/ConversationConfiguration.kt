package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.InteractiveMode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal val ChatsUiState.canApplyComposerDefaults: Boolean get() = selectedConversationId == null && !configurationEdited

internal fun ChatsUiState.withComposerSettings(
    settings: AppSettings,
    initialize: Boolean,
): ChatsUiState {
    val apply = initialize && canApplyComposerDefaults
    val applyEffort = apply && selectedAssistantId == null
    return withVoiceSettings(settings, initialize).copy(
        composerDefaults = settings,
        interactiveRequested = interactiveRequested && settings.interactiveMode == InteractiveMode.OnRequest,
        selectedModel = composerDefaultModel(settings, apply, applyEffort),
        instructions = if (apply) settings.instructions else instructions,
        reasoningEffort = if (applyEffort) settings.reasoningEffortsByModel[settings.model] else reasoningEffort,
        reasoningEffortOverridden =
            reasoningEffortOverridden || (applyEffort && settings.reasoningEffortsByModel.containsKey(settings.model)),
        showReasoning = settings.showReasoning,
        showIntermediateMessages = settings.showIntermediateMessages,
        showToolInvocations = settings.showToolInvocations,
        showRunStatusAndDuration = settings.showRunStatusAndDuration,
        selectedToolFunctions = settings.selectedToolFunctions,
        speechVoice = settings.voice,
    )
}

private fun ChatsUiState.withVoiceSettings(
    settings: AppSettings,
    initialize: Boolean,
): ChatsUiState {
    // Unrelated settings updates must not replace a model selected in the chat.
    if (!initialize &&
        settings.realtimeProvider == composerDefaults.realtimeProvider &&
        settings.realtimeModel == composerDefaults.realtimeModel
    ) {
        val sameModel = settings.realtimeProvider == realtimeProvider && settings.realtimeModel == realtimeModel
        val voiceChanged = settings.realtimeVoice != composerDefaults.realtimeVoice
        return if (sameModel && voiceChanged) copy(realtimeVoice = settings.realtimeVoice) else this
    }

    return copy(
        realtimeProvider = settings.realtimeProvider,
        realtimeModel = settings.realtimeModel,
        realtimeVoice = settings.realtimeVoice,
        voiceDelegationMode = null,
    )
}

private fun ChatsUiState.composerDefaultModel(
    settings: AppSettings,
    apply: Boolean,
    applyEffort: Boolean,
): String =
    when {
        applyEffort -> availableChatModel(settings.model, imageCatalog)
        apply -> settings.model
        else -> selectedModel
    }

internal fun reduceModelSelection(
    state: ChatsUiState,
    model: String,
): ChatReduction =
    ChatReduction(
        if (model == state.selectedModel) {
            state
        } else {
            state.copy(
                selectedModel = model,
                interactiveRequested = false,
                reasoningEffort =
                    state.composerDefaults.reasoningEffortsByModel[model].takeIf {
                        state.selectedConversationId == null &&
                            state.selectedAssistantId == null
                    },
                reasoningEffortOverridden =
                    state.selectedConversationId != null ||
                        (state.selectedAssistantId == null && state.composerDefaults.reasoningEffortsByModel.containsKey(model)),
                configurationEdited = true,
            )
        },
    )

internal fun ChatsUiState.reasoningSettings(conversation: ConversationSummary): JsonObject? {
    if (!reasoningEffortOverridden) return null
    val settings = conversation.llmSettings.orEmpty().toMutableMap()
    settings.remove("reasoningEffort")
    reasoningEffort?.takeIf { it in allowedReasoningEfforts() }?.let { settings["reasoningEffort"] = JsonPrimitive(it) }
    return JsonObject(settings)
}

internal fun ChatsUiState.newConversationSettings(): JsonObject? {
    if (selectedAssistantId != null || !reasoningEffortOverridden) return null
    val effort = reasoningEffort?.takeIf { it in allowedReasoningEfforts() } ?: return null
    return JsonObject(mapOf("reasoningEffort" to JsonPrimitive(effort)))
}

/** Cold deep links can select a conversation before its list and preferences have loaded. */
internal fun ChatsUiState.withMissingConfiguration(conversation: ConversationSummary): ChatsUiState =
    if (configurationEdited || selectedConversationId != conversation.id || conversations.any { it.id == conversation.id }) {
        this
    } else {
        applyConversationConfiguration(conversation)
    }

internal fun conversationListLoaded(
    state: ChatsUiState,
    conversations: List<ConversationSummary>,
): ChatsUiState {
    val missing = state.conversations.none { it.id == state.selectedConversationId }
    val selected = conversations.firstOrNull { it.id == state.selectedConversationId }
    val loaded =
        state.copy(
            conversations = state.reconcilePins(conversations),
            preview =
                state.preview?.takeIf { preview ->
                    selected?.fresh == false && conversations.any { it.id == preview.source.conversationId && it.fresh == false }
                },
            isLoading = false,
            delegationEnabled = selected?.delegationEnabled ?: state.delegationEnabled,
            agentTeam = if (selected != null) selected.agentTeam else state.agentTeam,
        )
    if (selected == null || selected.id == state.savingFreshId) return loaded
    if (missing && !state.configurationEdited) return loaded.applyConversationConfiguration(selected)
    return loaded.copy(fresh = selected.fresh, workUpdates = selected.workUpdates)
}

private fun ChatsUiState.reconcilePins(incoming: List<ConversationSummary>): List<ConversationSummary> {
    val previous = conversations.associateBy { it.id }
    // A complete list is authoritative, including a rollback to a server without navigation fields.
    return incoming.map { if (it.pinRevision == null) it else it.withKnownPin(previous[it.id]) }
}

private fun ChatsUiState.applyConversationConfiguration(conversation: ConversationSummary): ChatsUiState =
    copy(
        selectedModel = conversation.model,
        fresh = conversation.fresh,
        workUpdates = conversation.workUpdates,
        delegationEnabled = conversation.delegationEnabled,
        agentTeam = conversation.agentTeam,
        selectedAssistantId = conversation.assistantId,
        selectedProjectId = conversation.projectId,
        instructions = conversation.instructions.orEmpty(),
        reasoningEffort = conversation.reasoningEffort,
        reasoningEffortOverridden = false,
    )

internal fun reduceAssistantSelection(
    state: ChatsUiState,
    id: String?,
): ChatReduction {
    if (state.selectedConversationId != null ||
        (id == state.selectedAssistantId && !state.assistantPolicyUnresolved)
    ) {
        return ChatReduction(state)
    }
    return ChatReduction(
        state.copy(
            selectedAssistantId = id,
            interactiveRequested = false,
            assistantDelegationEnabled = null,
            assistantPolicyLoading = id != null,
            reasoningEffort = state.composerDefaults.reasoningEffortsByModel[state.selectedModel].takeIf { id == null },
            reasoningEffortOverridden = id == null && state.composerDefaults.reasoningEffortsByModel.containsKey(state.selectedModel),
            configurationEdited = true,
        ),
        ChatCommand.Remote.SelectAssistant(id),
    )
}

/** A complete list refresh can remove a previously authorized chat without a delete event. */
internal fun ChatsUiState.removedSelection(values: List<ConversationSummary>): String? {
    val id = selectedConversationId ?: return null
    val selected = conversations.firstOrNull { it.id == id } ?: return null
    if (selected.messagePagingSupported != true || values.any { it.id == id }) return null
    return id
}
