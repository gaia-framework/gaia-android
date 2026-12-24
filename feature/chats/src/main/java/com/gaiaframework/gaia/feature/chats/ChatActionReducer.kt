package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.model.WorkUpdates
import com.gaiaframework.gaia.core.ui.companion.CompanionSubmission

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
            val deskPrompt: String?,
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

        data class History(
            val action: ChatsAction.History,
        ) : Remote

        data object RefreshConversations : Remote

        data object RefreshChatDefaults : Remote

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

        data class Send(
            val companion: CompanionSubmission?,
        ) : Remote

        sealed interface Policy : Remote {
            val id: String
        }

        data class SetWorkUpdates(
            override val id: String,
            val value: WorkUpdates,
        ) : Policy

        data class SetFresh(
            override val id: String,
            val fresh: Boolean,
        ) : Policy

        data class TeamPresets(
            val action: ChatsAction.TeamPresets,
        ) : Remote

        data class SetDelegation(
            val enabled: Boolean,
            val team: TeamChoice? = null,
        ) : Remote

        data object DeleteConversation : Remote

        data object RenameConversation : Remote

        data object CancelRun : Remote

        data object RecoverApproval : Remote

        data class DecideApproval(
            val decision: ChatsAction.DecideApproval,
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
            is ChatsAction.AnswerAction -> reduceAnswer(state, action)
            is ChatsAction.Composer -> reduceComposer(state, action)
            ChatsAction.RefreshChatDefaults -> ChatReduction(state.copy(chatDefaults = null), ChatCommand.Remote.RefreshChatDefaults)
            is ChatsAction.FreshChanged -> reduceChatFresh(state, action.fresh)
            is ChatsAction.WorkUpdatesChanged -> reduceChatWork(state, action.value)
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

        return state.clearTranscript().copy(
            selectedConversationId = null,
            interactiveRequested = false,
            sourceMessageId = null,
            computerTarget = null,
            selectedAssistantId = launch.assistantId,
            selectedProjectId = null,
            assistantDelegationEnabled = null,
            assistantPolicyLoading = launch.assistantId != null,
            fresh = if (launch.regularDeskChat) false else null,
            workUpdates = null,
            delegationEnabled = null,
            agentTeam = null,
            delegationSaving = false,
            delegationRecoveryRequired = false,
            selectedModel = defaults.model,
            instructions = defaults.instructions,
            reasoningEffort =
                if (launch.assistantId == null) defaults.reasoningEffortsByModel[defaults.model] else null,
            reasoningEffortOverridden =
                launch.assistantId == null && defaults.reasoningEffortsByModel.containsKey(defaults.model),
            configurationEdited = false,
            runs = emptyList(),
            draft = draft,
            attachments = emptyList(),
            videoReview = MediaReviewDraft(),
            audioReview = MediaReviewDraft(),
            uploadProgress = null,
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
                    ChatCommand.Local.Initialize(action.route, action.requestGeneration, action.deskPrompt),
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
            is ChatsAction.DelegationChanged -> reduceDelegation(state, action)
            is ChatsAction.SelectAssistant -> reduceAssistantSelection(state, action.id)
            is ChatsAction.ModelSelection -> reduceModelChoice(state, action)
            is ChatsAction.InstructionsChanged -> ChatReduction(state.copy(instructions = action.value, configurationEdited = true))
            is ChatsAction.VoiceSelection -> reduceVoiceSelection(state, action)
            is ChatsAction.ChooseComputer -> reduceComputerChoice(state, action.target)
        }

    private fun reduceAnswer(
        state: ChatsUiState,
        action: ChatsAction.AnswerAction,
    ): ChatReduction =
        when (action) {
            ChatsAction.ToggleInteractive -> ChatReduction(state.copy(interactiveRequested = !state.interactiveRequested))
            is ChatsAction.AddAnswerDraft ->
                if (action.conversationId == state.selectedConversationId && state.canAddAnswerDraft) {
                    reduceComposer(state, ChatsAction.DraftChanged(action.value))
                } else {
                    ChatReduction(state)
                }
        }

    private fun reduceModelChoice(
        state: ChatsUiState,
        action: ChatsAction.ModelSelection,
    ): ChatReduction =
        when (action) {
            is ChatsAction.FastMode -> ChatReduction(state.setFastMode(action.enabled))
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
                            voiceDelegationMode = null,
                        )
                    },
                )
            }
            is ChatsAction.SelectVoiceDelegation -> ChatReduction(state.copy(voiceDelegationMode = action.mode))
            is ChatsAction.SelectVoice -> ChatReduction(state.copy(realtimeVoice = action.id))
        }

    private fun reduceDelegation(
        state: ChatsUiState,
        action: ChatsAction.DelegationChanged,
    ): ChatReduction {
        val enabled = action.enabled
        val team = action.team.takeIf { enabled }
        if (!state.teamPresets.permits(team, state.selectedProjectId)) return ChatReduction(state)
        if (state.delegationSaving || state.isSending) return ChatReduction(state)
        return ChatReduction(
            state.copy(delegationEnabled = enabled, agentTeam = team, delegationSaving = state.selectedConversationId != null),
            if (state.selectedConversationId == null) ChatCommand.None else ChatCommand.Remote.SetDelegation(enabled, team),
        )
    }

    private fun reduceImages(
        state: ChatsUiState,
        action: ChatsAction.ImageComposer,
    ): ChatReduction =
        when (action) {
            is ChatsAction.AttachmentError -> ChatReduction(state.copy(errorMessage = action.message))
            is ChatsAction.LocalMedia -> reduceLocalMedia(state, action)
            is ChatsAction.UseImageForEdit -> persistSelection(selectSavedImage(state, action.image))
            is ChatsAction.RemoveSavedImage ->
                persistSelection(
                    state.copy(savedImages = state.savedImages.filterNot { it.mediaId == action.id }),
                )
            is ChatsAction.PaintImage -> changePaintedSelection(state, action)
            ChatsAction.RetryImageDiscovery -> ChatReduction(state, ChatCommand.Remote.LoadImageCatalog)
            is ChatsAction.RemoveImage ->
                persistSelection(state.removeAttachment(action.id))
        }

    private fun reduceLocalMedia(
        state: ChatsUiState,
        action: ChatsAction.LocalMedia,
    ): ChatReduction =
        when (action) {
            is ChatsAction.AddImage -> persistSelection(addImages(state, listOf(action)))
            is ChatsAction.AddFiles -> persistSelection(addImages(state, action.files))
            is ChatsAction.AddUploads -> persistSelection(state.addUploads(action.sources))
            is ChatsAction.ConfigureAudio -> ChatReduction(state.copy(audioReview = action.review))
            is ChatsAction.ConfigureVideo -> ChatReduction(state.configureVideo(action))
        }

    private fun reduceRun(
        state: ChatsUiState,
        action: ChatsAction.Run,
    ): ChatReduction =

        when (action) {
            is ChatsAction.Send ->
                sendMessage(state, action.companion)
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
                is ChatsAction.DecideApproval -> ChatCommand.Remote.DecideApproval(action)
                ChatsAction.RecoverApproval -> ChatCommand.Remote.RecoverApproval
            },
        )

    private fun reduceConversation(
        state: ChatsUiState,
        action: ChatsAction.Conversation,
    ): ChatReduction =
        when (action) {
            is ChatsAction.TeamPresets -> ChatReduction(state, ChatCommand.Remote.TeamPresets(action))
            is ChatsAction.History -> ChatReduction(state, ChatCommand.Remote.History(action))
            is ChatsAction.Naming -> reduceConversationNaming(state, action)
            is ChatsAction.RequestDelete -> ChatReduction(state.copy(deleteCandidate = action.conversation))
            ChatsAction.DismissDelete -> ChatReduction(state.copy(deleteCandidate = null))
            ChatsAction.ConfirmDelete -> ChatReduction(state, ChatCommand.Remote.DeleteConversation)
            ChatsAction.ClearError -> ChatReduction(state.copy(errorMessage = null))
        }

    private fun addImages(
        state: ChatsUiState,
        files: List<ChatsAction.AddImage>,
    ): ChatsUiState {
        if (files.any { it.bytes.isEmpty() }) return state.copy(errorMessage = "Choose nonempty files.")
        state.attachmentLimitIssue(adding = files)?.let { return state.copy(errorMessage = it) }
        val attachments = files.map { state.attachment(it) }
        val next = state.copy(attachments = state.attachments + attachments)
        return next.attachmentLimitIssue()?.let { state.copy(errorMessage = it) } ?: next
    }

    private fun selectSavedImage(
        state: ChatsUiState,
        image: SavedImageReference,
    ): ChatsUiState {
        if (image.mediaId.isBlank() || state.savedImages.any { it.mediaId == image.mediaId }) return state
        state.attachmentLimitIssue(addingSaved = true)?.let { return state.copy(errorMessage = it) }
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
    if (state.hasAudioOrVideo) {
        ChatReduction(state.copy(errorMessage = "Remove the audio and video attachments before starting voice."))
    } else {
        ChatReduction(state, ChatCommand.Remote.StartInlineVoice(action.supportsSubagents))
    }

private fun sendMessage(
    state: ChatsUiState,
    companion: CompanionSubmission?,
): ChatReduction =
    state.mediaIssue?.let { ChatReduction(state.copy(errorMessage = it)) } ?: ChatReduction(state, ChatCommand.Remote.Send(companion))

private fun persistableDraft(
    state: ChatsUiState,
    text: String,
): ChatDraft = ChatDraft(state.selectedConversationId, if (state.savedImages.isEmpty() && state.attachments.isEmpty()) text else "")

private fun persistSelection(state: ChatsUiState): ChatReduction =
    ChatReduction(state, ChatCommand.Local.PersistDraft(persistableDraft(state, state.draft)))
