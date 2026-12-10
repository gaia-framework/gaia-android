package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.SavedImageReference
import java.util.Base64
import java.util.UUID

internal data class ChatReduction(
    val state: ChatsUiState,
    val command: ChatCommand = ChatCommand.None,
)

internal sealed interface ChatCommand {
    data object None : ChatCommand

    sealed interface Local : ChatCommand {
        data class Initialize(
            val route: String?,
            val requestGeneration: Long,
        ) : Local

        data class PersistDraft(
            val draft: ChatDraft,
        ) : Local

        data class UpdateVisibility(
            val ownerId: String,
            val visible: Boolean,
        ) : Local

        data object ClearActiveConversation : Local
    }

    sealed interface Remote : ChatCommand {
        sealed interface Voice : Remote

        sealed interface Speech : Remote

        data object Refresh : Remote

        data object RefreshConversations : Remote

        data object LoadImageCatalog : Remote

        data class ReviewVoiceSession(
            val sessionId: String,
        ) : Remote

        data class SelectConversation(
            val id: String,
        ) : Remote

        data class SelectAssistant(
            val id: String?,
        ) : Remote

        data object Send : Remote

        data class SetFresh(
            val id: String,
            val fresh: Boolean,
        ) : Remote

        data class SetDelegation(
            val enabled: Boolean,
        ) : Remote

        data object DeleteConversation : Remote

        data object RenameConversation : Remote

        data object CancelRun : Remote

        data object RecoverApproval : Remote

        data class DecideApproval(
            val approved: Boolean,
        ) : Remote

        data class StartInlineVoice(
            val supportsSubagents: Boolean,
        ) : Voice

        data object StopInlineVoice : Voice

        data class SpeakMessage(
            val id: String,
        ) : Speech

        data object StopSpeech : Speech
    }
}

internal object ChatActionReducer {
    fun reduce(
        state: ChatsUiState,
        action: ChatsAction,
        restoredDraft: ChatDraft,
    ): ChatReduction =
        when (action) {
            is ChatsAction.Navigation -> reduceNavigation(state, action, restoredDraft)
            is ChatsAction.Composer -> reduceComposer(state, action)
            is ChatsAction.Run -> reduceRun(state, action)
            is ChatsAction.Conversation -> reduceConversation(state, action)
        }

    fun newChat(
        state: ChatsUiState,
        restoredDraft: ChatDraft,
        launch: ChatLaunch = ChatLaunch(newChat = true),
    ): ChatsUiState {
        val draft = launch.prompt.ifBlank { restoredDraft.takeIf { it.conversationId == null }?.text.orEmpty() }
        val defaults = state.composerDefaults

        return state.copy(
            selectedConversationId = null,
            computerTarget = null,
            selectedAssistantId = launch.assistantId,
            assistantDelegationEnabled = null,
            assistantPolicyLoading = launch.assistantId != null,
            fresh = null,
            delegationEnabled = null,
            delegationSaving = false,
            delegationRecoveryRequired = false,
            selectedModel = defaults.model,
            instructions = defaults.instructions,
            reasoningEffort =
                if (launch.assistantId == null) defaults.reasoningEffortsByModel[defaults.model] else null,
            reasoningEffortOverridden =
                launch.assistantId == null && defaults.reasoningEffortsByModel.containsKey(defaults.model),
            configurationEdited = false,
            messages = emptyList(),
            runs = emptyList(),
            draft = draft,
            attachments = emptyList(),
            savedImages = emptyList(),
            presentationRunId = null,
            resultMessageId = null,
            subagentParentByResult = emptyMap(),
            delegatedParentIds = emptySet(),
            subagentHistoryError = null,
            approvalSubmitting = false,
            approvalRecoveryRequired = false,
            runReconnecting = false,
            runDiscoveryPending = false,
            runDiscoveryFailed = false,
            activeRunId = null,
            executionPause = null,
            pendingApproval = null,
            isSending = false,
            lastSequence = null,
            streamedContent = emptyList(),
            streamedWebSources = null,
            reasoning = "",
            showConversationList = false,
            cameraRequestKey = state.cameraRequestKey + if (launch.openCamera) 1 else 0,
            errorMessage = null,
        )
    }

    private fun refresh(
        state: ChatsUiState,
        action: ChatsAction.Navigation,
    ): ChatReduction {
        val command =
            when (action) {
                ChatsAction.RefreshConversations -> ChatCommand.Remote.RefreshConversations
                else -> ChatCommand.Remote.Refresh
            }
        return ChatReduction(state, command)
    }

    private fun reduceNavigation(
        state: ChatsUiState,
        action: ChatsAction.Navigation,
        restoredDraft: ChatDraft,
    ): ChatReduction =
        when (action) {
            is ChatsAction.BeginImageDraft -> ChatReduction(state)
            is ChatsAction.Initialize ->
                ChatReduction(
                    state,
                    ChatCommand.Local.Initialize(action.route, action.requestGeneration),
                )
            ChatsAction.Refresh, ChatsAction.RefreshConversations -> refresh(state, action)
            is ChatsAction.ReviewVoiceSession -> ChatReduction(state, ChatCommand.Remote.ReviewVoiceSession(action.sessionId))
            ChatsAction.NewChat -> ChatReduction(newChat(state, restoredDraft), ChatCommand.Local.ClearActiveConversation)
            is ChatsAction.SelectConversation -> ChatReduction(state, ChatCommand.Remote.SelectConversation(action.id))
            is ChatsAction.ScreenVisibilityChanged ->
                ChatReduction(
                    state,
                    ChatCommand.Local.UpdateVisibility(action.ownerId, action.visible),
                )
            ChatsAction.BackToList ->
                ChatReduction(
                    state.copy(showConversationList = true, errorMessage = null),
                    ChatCommand.Local.ClearActiveConversation,
                )
        }

    private fun reduceComposer(
        state: ChatsUiState,
        action: ChatsAction.Composer,
    ): ChatReduction =

        when (action) {
            is ChatsAction.DraftChanged ->
                ChatReduction(
                    state.copy(draft = action.value),
                    ChatCommand.Local.PersistDraft(persistableDraft(state, action.value)),
                )
            is ChatsAction.ImageComposer -> reduceImages(state, action)
            is ChatsAction.FreshChanged -> {
                val id = state.selectedConversationId
                if (id == null) {
                    ChatReduction(state.copy(fresh = action.fresh))
                } else if (state.savingFreshId != null || action.fresh == null) {
                    ChatReduction(state)
                } else {
                    ChatReduction(state.copy(savingFreshId = id), ChatCommand.Remote.SetFresh(id, action.fresh))
                }
            }
            is ChatsAction.DelegationChanged -> reduceDelegation(state, action.enabled)
            is ChatsAction.SelectAssistant -> reduceAssistantSelection(state, action.id)
            is ChatsAction.ModelSelection -> reduceModelChoice(state, action)
            is ChatsAction.InstructionsChanged -> ChatReduction(state.copy(instructions = action.value, configurationEdited = true))
            is ChatsAction.VoiceSelection -> reduceVoiceSelection(state, action)
            is ChatsAction.ChooseComputer -> reduceComputerChoice(state, action.target)
        }

    private fun reduceModelChoice(
        state: ChatsUiState,
        action: ChatsAction.ModelSelection,
    ): ChatReduction =
        when (action) {
            is ChatsAction.SelectModel -> reduceModelSelection(state, action.model)
            is ChatsAction.SelectReasoningEffort -> reduceReasoningSelection(state, action.value)
        }

    // A Computer chosen for one conversation must not follow the user into another.
    private fun reduceComputerChoice(
        state: ChatsUiState,
        target: ComputerTarget,
    ): ChatReduction =
        ChatReduction(if (target.conversationId == state.selectedConversationId) state.copy(computerTarget = target) else state)

    private fun reduceVoiceSelection(
        state: ChatsUiState,
        action: ChatsAction.VoiceSelection,
    ): ChatReduction =

        when (action) {
            is ChatsAction.SelectVoiceModel -> {
                val model = state.voiceModels.firstOrNull { it.id == action.id }
                ChatReduction(
                    if (model == null) {
                        state
                    } else {
                        state.copy(
                            realtimeProvider = model.provider,
                            realtimeModel = model.providerModel,
                            realtimeVoice = model.defaultVoice,
                        )
                    },
                )
            }
            is ChatsAction.SelectVoice -> ChatReduction(state.copy(realtimeVoice = action.id))
        }

    private fun reduceDelegation(
        state: ChatsUiState,
        enabled: Boolean,
    ): ChatReduction {
        if (state.delegationSaving || state.isSending) return ChatReduction(state)
        return ChatReduction(
            state.copy(delegationEnabled = enabled, delegationSaving = state.selectedConversationId != null),
            if (state.selectedConversationId == null) ChatCommand.None else ChatCommand.Remote.SetDelegation(enabled),
        )
    }

    private fun reduceImages(
        state: ChatsUiState,
        action: ChatsAction.ImageComposer,
    ): ChatReduction =

        when (action) {
            is ChatsAction.AttachmentError -> ChatReduction(state.copy(errorMessage = action.message))
            is ChatsAction.AddImage -> persistSelection(addImage(state, action))
            is ChatsAction.UseImageForEdit -> persistSelection(selectSavedImage(state, action.image))
            is ChatsAction.RemoveSavedImage ->
                persistSelection(
                    state.copy(savedImages = state.savedImages.filterNot { it.mediaId == action.id }),
                )
            is ChatsAction.PaintImage -> changePaintedSelection(state, action)
            ChatsAction.RetryImageDiscovery -> ChatReduction(state, ChatCommand.Remote.LoadImageCatalog)
            is ChatsAction.RemoveImage ->
                persistSelection(state.copy(attachments = state.attachments.filterNot { it.id == action.id }))
        }

    private fun persistSelection(state: ChatsUiState): ChatReduction =
        ChatReduction(state, ChatCommand.Local.PersistDraft(persistableDraft(state, state.draft)))

    private fun reduceRun(
        state: ChatsUiState,
        action: ChatsAction.Run,
    ): ChatReduction =

        when (action) {
            ChatsAction.Send ->
                sendMessage(state)
            ChatsAction.CancelRun -> ChatReduction(state, ChatCommand.Remote.CancelRun)
            is ChatsAction.Approval -> reduceApproval(state, action)
            is ChatsAction.StartInlineVoice -> startVoice(state, action)
            ChatsAction.StopInlineVoice -> ChatReduction(state, ChatCommand.Remote.StopInlineVoice)
            is ChatsAction.SpeakMessage -> ChatReduction(state, ChatCommand.Remote.SpeakMessage(action.id))
            ChatsAction.StopSpeech -> ChatReduction(state, ChatCommand.Remote.StopSpeech)
        }

    private fun reduceApproval(
        state: ChatsUiState,
        action: ChatsAction.Approval,
    ): ChatReduction =
        ChatReduction(
            state,
            when (action) {
                ChatsAction.Approve -> ChatCommand.Remote.DecideApproval(true)
                ChatsAction.Reject -> ChatCommand.Remote.DecideApproval(false)
                ChatsAction.RecoverApproval -> ChatCommand.Remote.RecoverApproval
            },
        )

    private fun persistableDraft(
        state: ChatsUiState,
        text: String,
    ): ChatDraft = ChatDraft(state.selectedConversationId, if (state.savedImages.isEmpty() && state.attachments.isEmpty()) text else "")

    private fun reduceConversation(
        state: ChatsUiState,
        action: ChatsAction.Conversation,
    ): ChatReduction =
        when (action) {
            is ChatsAction.Naming -> reduceConversationNaming(state, action)
            is ChatsAction.RequestDelete -> ChatReduction(state.copy(deleteCandidate = action.conversation))
            ChatsAction.DismissDelete -> ChatReduction(state.copy(deleteCandidate = null))
            ChatsAction.ConfirmDelete -> ChatReduction(state, ChatCommand.Remote.DeleteConversation)
            ChatsAction.ClearError -> ChatReduction(state.copy(errorMessage = null))
        }

    private fun addImage(
        state: ChatsUiState,
        action: ChatsAction.AddImage,
    ): ChatsUiState {
        val withVideo = action.mimeType == "video/mp4" || state.attachments.any { it.mimeType == "video/mp4" }
        if (withVideo && state.attachments.size + state.savedImages.size >= 5) {
            return state.copy(errorMessage = "A video message can include up to five attachments.")
        }
        if (action.bytes.isEmpty() || state.attachments.size >= MAX_ATTACHMENTS) return state

        val encodedSize = ((action.bytes.size.toLong() + 2) / 3) * 4

        if (state.attachments.sumOf { it.base64.length.toLong() } + encodedSize >
            (if (withVideo) 24L * 1024 * 1024 else MAX_ENCODED_ATTACHMENT_CHARS)
        ) {
            return state.copy(
                errorMessage =
                    if (withVideo) {
                        "Video messages allow up to 18 MiB of attachments."
                    } else {
                        "Selected photos exceed the 15 MiB total upload limit. Remove a photo or choose smaller images."
                    },
            )
        }

        val attachment =
            ChatImageAttachment(
                id = UUID.randomUUID().toString(),
                displayName = action.name,
                mimeType = action.mimeType,
                base64 = Base64.getEncoder().encodeToString(action.bytes),
            )
        return state.copy(attachments = state.attachments + attachment)
    }

    private const val MAX_ATTACHMENTS = 6
    private const val MAX_ENCODED_ATTACHMENT_CHARS = 20L * 1024 * 1024

    private fun selectSavedImage(
        state: ChatsUiState,
        image: SavedImageReference,
    ): ChatsUiState {
        if (image.mediaId.isBlank() || state.savedImages.any { it.mediaId == image.mediaId }) return state
        if (state.savedImages.size >=
            state.imageCatalog.maximumReferences
        ) {
            return state.copy(errorMessage = "This server allows up to ${state.imageCatalog.maximumReferences} saved image references.")
        }

        return state.copy(
            savedImages = state.savedImages + image.copy(paintedDraft = null, editMaskMediaId = null),
            imageSelectionVersion =
                state.imageSelectionVersion + 1,
        )
    }
}

private fun changePaintedSelection(
    state: ChatsUiState,
    action: ChatsAction.PaintImage,
): ChatReduction {
    val first = state.savedImages.firstOrNull() ?: return ChatReduction(state)
    if (state.isSending || first.mediaId != action.imageId) return ChatReduction(state)
    val selection = action.selection
    if (selection != null && selection.sourceMediaId != first.mediaId) return ChatReduction(state)
    return ChatReduction(state.copy(savedImages = listOf(first.copy(paintedDraft = selection)) + state.savedImages.drop(1)))
}

private fun startVoice(
    state: ChatsUiState,
    action: ChatsAction.StartInlineVoice,
): ChatReduction =
    if (state.attachments.any { it.mimeType == "video/mp4" }) {
        ChatReduction(state.copy(errorMessage = "Remove the video before starting voice."))
    } else {
        ChatReduction(state, ChatCommand.Remote.StartInlineVoice(action.supportsSubagents))
    }

private fun sendMessage(state: ChatsUiState): ChatReduction =
    state.videoIssue?.let { ChatReduction(state.copy(errorMessage = it)) } ?: ChatReduction(state, ChatCommand.Remote.Send)
