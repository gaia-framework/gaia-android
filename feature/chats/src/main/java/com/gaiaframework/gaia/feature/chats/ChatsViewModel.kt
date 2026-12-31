package com.gaiaframework.gaia.feature.chats

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.TeamPresetChange
import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.domain.chat.TeamPresets
import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.domain.features.UnavailableImageCatalog
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.features.VerifiedDeskSchedules
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.domain.voice.control
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.ChatDefaults
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.MessageWebSources
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunExecutionPause
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.model.SourcePreview
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.WorkUpdates
import com.gaiaframework.gaia.core.model.deletedConversationId
import com.gaiaframework.gaia.core.model.reservedChatTool
import com.gaiaframework.gaia.core.model.resolveVoiceModel
import com.gaiaframework.gaia.core.model.voiceTools
import com.gaiaframework.gaia.core.notifications.ActiveConversationTracker
import com.gaiaframework.gaia.core.ui.companion.CompanionSubmission
import com.gaiaframework.gaia.feature.chats.answers.AnswerSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ChatImageAttachment(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val base64: String,
    val audioDurationUs: Long? = null,
    val uploadSource: ChatUploadSource? = null,
    val sizeBytes: Long? = uploadSource?.sizeBytes,
    val mediaId: String? = null,
)

data class ChatsUiState(
    val conversations: List<ConversationSummary> = emptyList(),
    val messages: List<ConversationMessage> = emptyList(),
    val runs: List<Run> = emptyList(),
    val assistants: List<Assistant> = emptyList(),
    val selectedConversationId: String? = null,
    val sourceMessageId: String? = null,
    val computerTarget: ComputerTarget? = null,
    val selectedAssistantId: String? = null,
    val selectedProjectId: String? = null,
    val assistantDelegationEnabled: Boolean? = null,
    val assistantPolicyLoading: Boolean = false,
    val fresh: Boolean? = null,
    val chatDefaults: ChatDefaults? = null,
    val workUpdates: WorkUpdates? = null,
    val savingFreshId: String? = null,
    val delegationEnabled: Boolean? = null,
    val agentTeam: TeamChoice? = null,
    val teamPresets: TeamPresetState = TeamPresetState(),
    val delegationSaving: Boolean = false,
    val delegationRecoveryRequired: Boolean = false,
    val selectedModel: String = AppSettings().model,
    val instructions: String = "",
    val draft: String = "",
    val attachments: List<ChatImageAttachment> = emptyList(),
    val savedImages: List<SavedImageReference> = emptyList(),
    val videoExecutionByModel: Map<String, String> = emptyMap(),
    val videoReview: MediaReviewDraft = MediaReviewDraft(),
    val audioReview: MediaReviewDraft = MediaReviewDraft(),
    val uploadProgress: ChatUploadProgress? = null,
    val fastModels: Set<String> = emptySet(),
    val imageCatalog: ImageCatalog = ImageCatalog(discoveryFailed = true),
    val selectedToolFunctions: List<String> = emptyList(),
    val interactiveRequested: Boolean = false,
    val imageSelectionVersion: Int = 0,
    val presentationRunId: String? = null,
    val resultMessageId: String? = null,
    val subagentParentByResult: Map<String, String> = emptyMap(),
    val delegatedParentIds: Set<String> = emptySet(),
    val subagentHistoryError: String? = null,
    val presentationAliases: Map<String, String> = emptyMap(),
    val approvalSubmitting: Boolean = false,
    val approvalRecoveryRequired: Boolean = false,
    val runReconnecting: Boolean = false,
    val runDiscoveryPending: Boolean = false,
    val runDiscoveryFailed: Boolean = false,
    val isolatedDraft: Boolean = false,
    val streamedContent: List<RunContent> = emptyList(),
    val streamedWebSources: MessageWebSources? = null,
    val reasoning: String = "",
    val activeRunId: String? = null,
    val pendingApproval: PendingRunApproval? = null,
    val deleteCandidate: ConversationSummary? = null,
    val isLoading: Boolean = true,
    val conversationListError: String? = null,
    val isLoadingMessages: Boolean = false,
    val isSending: Boolean = false,
    val executionPause: RunExecutionPause? = null,
    val showConversationList: Boolean = true,
    val cameraRequestKey: Int = 0,
    val lastSequence: Long? = null,
    val errorMessage: String? = null,
    val showReasoning: Boolean = true,
    val showIntermediateMessages: Boolean = true,
    val showToolInvocations: Boolean = true,
    val showRunStatusAndDuration: Boolean = true,
    val realtimeProvider: String = "openai",
    val realtimeModel: String = "",
    val realtimeVoice: String = "",
    val voiceDelegationMode: String? = null,
    val voiceModels: List<VoiceModel> = emptyList(),
    val voiceDefaultModels: Map<String, String> = emptyMap(),
    val speechVoice: String = "",
    val speakingMessageId: String? = null,
    val reasoningEffort: String? = null,
    val reasoningEffortOverridden: Boolean = false,
    val configurationEdited: Boolean = false,
    val composerDefaults: AppSettings = AppSettings(),
    val rename: ConversationRenameState? = null,
    val window: TranscriptWindow = TranscriptWindow(),
    val restoreAnchor: String? = null,
    val pinning: Set<String> = emptySet(),
    val preview: SourcePreview? = null,
    val streamedSources: List<ConversationSource> = emptyList(),
    val pendingTriggerId: String? = null,
)

sealed interface ChatsAction {
    sealed interface Navigation : ChatsAction

    sealed interface Composer : ChatsAction

    data class ChooseComputer(
        val target: ComputerTarget,
    ) : Composer

    sealed interface ImageComposer : Composer

    sealed interface VoiceSelection : Composer

    sealed interface ModelSelection : Composer

    sealed interface Run : ChatsAction

    sealed interface Approval : Run

    sealed interface Conversation : ChatsAction

    sealed interface History : Conversation

    data class Pin(
        val id: String,
        val revision: Long,
        val pinned: Boolean,
    ) : History

    data class Page(
        val direction: TranscriptDirection,
    ) : History

    data class Viewed(
        val id: String,
        val ids: Set<String>,
    ) : History

    data class Preview(
        val source: ConversationSource? = null,
        val answer: String? = null,
    ) : History

    data object OpenSource : History

    sealed interface Naming : Conversation

    data class RequestRename(
        val conversation: ConversationSummary,
    ) : Naming

    data class RenameTitleChanged(
        val value: String,
    ) : Naming

    data object DismissRename : Naming

    data object ConfirmRename : Naming

    data class Initialize(
        val route: String?,
        val requestGeneration: Long = 0,
        val deskPrompt: String? = null,
    ) : Navigation

    data object Refresh : Navigation

    data object RefreshConversations : Navigation

    data object RefreshChatDefaults : ChatsAction

    data class ReviewVoiceSession(
        val sessionId: String,
    ) : Navigation

    data object NewChat : Navigation

    data class BeginImageDraft(
        val image: SavedImageReference,
    ) : Navigation

    data class SelectConversation(
        val id: String,
    ) : Navigation

    data class ScreenVisibilityChanged(
        val ownerId: String,
        val visible: Boolean,
    ) : Navigation

    data object BackToList : Navigation

    sealed interface AnswerAction : ChatsAction

    data object ToggleInteractive : AnswerAction

    data class AddAnswerDraft(
        val conversationId: String,
        val value: String,
    ) : AnswerAction

    data class DraftChanged(
        val value: String,
    ) : Composer

    data class AttachmentError(
        val message: String,
    ) : ImageComposer

    sealed interface LocalMedia : ImageComposer

    data class AddImage(
        val name: String,
        val mimeType: String,
        val bytes: ByteArray,
        val audioDurationUs: Long? = null,
    ) : LocalMedia

    data class AddFiles(
        val files: List<AddImage>,
    ) : LocalMedia

    data class AddUploads(
        val sources: List<ChatUploadSource>,
    ) : LocalMedia

    data class ConfigureAudio(
        val review: MediaReviewDraft,
    ) : LocalMedia

    data class FastMode(
        val enabled: Boolean,
    ) : ModelSelection

    data class ConfigureVideo(
        val execution: String?,
        val review: MediaReviewDraft? = null,
    ) : LocalMedia

    data class RemoveImage(
        val id: String,
    ) : ImageComposer

    data class UseImageForEdit(
        val image: SavedImageReference,
    ) : ImageComposer

    data class RemoveSavedImage(
        val id: String,
    ) : ImageComposer

    data class PaintImage(
        val imageId: String,
        val selection: com.gaiaframework.gaia.core.model.PaintedImageDraft?,
    ) : ImageComposer

    data object RetryImageDiscovery : ImageComposer

    data class SelectAssistant(
        val id: String?,
    ) : Composer

    data class SelectModel(
        val model: String,
    ) : ModelSelection

    data class InstructionsChanged(
        val value: String,
    ) : Composer

    data class WorkUpdatesChanged(
        val value: WorkUpdates,
    ) : ChatsAction

    data class FreshChanged(
        val fresh: Boolean?,
    ) : ChatsAction

    data class TeamPresets(
        val change: TeamPresetChange? = null,
    ) : Conversation

    data class DelegationChanged(
        val enabled: Boolean,
        val team: TeamChoice? = null,
    ) : Composer

    data class SelectReasoningEffort(
        val value: String?,
    ) : ModelSelection

    data class SelectVoiceModel(
        val id: String,
    ) : VoiceSelection

    data class SelectVoiceDelegation(
        val mode: String?,
    ) : VoiceSelection

    data class SelectVoice(
        val id: String,
    ) : VoiceSelection

    data class Send(
        val companion: CompanionSubmission? = null,
    ) : Run

    data object CancelRun : Run

    data class DecideApproval(
        val runId: String,
        val reviewed: PendingRunApproval,
        val approved: Boolean,
        val schedules: VerifiedDeskSchedules? = null,
    ) : Approval

    data object RecoverApproval : Approval

    data class StartInlineVoice(
        val supportsSubagents: Boolean = false,
    ) : Run

    data object StopInlineVoice : Run

    data class SpeakMessage(
        val id: String,
    ) : Run

    data object StopSpeech : Run

    data class RequestDelete(
        val conversation: ConversationSummary,
    ) : Conversation

    data object DismissDelete : Conversation

    data object ConfirmDelete : Conversation

    data object ClearError : Conversation
}

@HiltViewModel
class ChatsViewModel
    @Inject
    constructor(
        private val dependencies: ChatDependencies,
        runStarter: ChatRunStarter,
        private val activeConversation: ActiveConversationTracker,
        private val userEvents: UserEventRepository,
        private val voice: ChatVoiceCoordinator,
        private val imageCatalog: ImageCatalogRepository = UnavailableImageCatalog,
    ) : ViewModel() {
        private val savedState get() = dependencies.savedState
        private val mutableState = MutableStateFlow(ChatsUiState())
        internal val code = dependencies.code?.let { ChatCodeController(it, viewModelScope) }
        internal val inspector = dependencies.inspection?.let { RunInspectorController(it, viewModelScope, voice.sessions.state) }
        private var currentAnswers: AnswerSession? = null

        internal val answers: (String?) -> AnswerSession = { conversation ->
            currentAnswers?.takeIf { it.conversation == conversation }
                ?: AnswerSession(conversation, viewModelScope, dependencies.answers?.repository, dependencies.answers)
                    .also { currentAnswers = it }
        }

        private val imageDiscovery = ChatImageDiscovery()
        private val presets =
            TeamPresets(dependencies.teams) { snapshot ->
                mutableState.update { it.copy(teamPresets = snapshot) }
            }
        private val delegation = ChatDelegationUpdater(dependencies.conversations)
        private val assistantPolicy = ChatAssistantPolicyLoader(dependencies.assistants)
        val state: StateFlow<ChatsUiState> = mutableState.asStateFlow()
        private val voiceSessions get() = voice.sessions
        val voiceEntryPlayback =
            voice.entryPlayback?.state
                ?: MutableStateFlow(
                    com.gaiaframework.gaia.core.domain.voice
                        .VoiceEntryPlaybackState(),
                ).asStateFlow()
        val stopVoiceEntryPlayback: () -> Unit = { voice.entryPlayback?.stop() }
        val voiceEntryPlaybackEnded: (Long) -> Unit = { voice.entryPlayback?.ended(it) }
        val voiceSessionState = voice.sessions.state

        val voiceReviewState = voice.reviewState
        val voiceHistoryState = voice.historyState
        val voiceHistoryVisible = voice.historyVisible
        val voiceHistoryReview = voice.historyReview
        val callHistoryState = voice.calls.state
        val loadCallHistory: (Boolean) -> Unit = { older ->
            mutableState.value.selectedConversationId?.let { voice.calls.load(viewModelScope, it, older) }
        }

        val openCallHistory: (String) -> Unit = { id ->
            voice.openHistory(viewModelScope, id, mutableState.value.selectedConversationId)
        }
        private var restoredDraft = ChatDraft(null, "")
        private var draftWriteJob: Job? = null
        private var chatDefaultsJob: Job? = null
        private val submission = ChatSubmission(mutableState, dependencies, runStarter, code)

        @Volatile
        private var selectionGeneration = 0L
            set(value) {
                inspector?.experience?.reset()
                continuity.reset()
                savedState.remove<String>(READING_CHAT)
                savedState.remove<String>(READING_ANCHOR)
                field = value
            }

        private var recoveryGeneration = 0L
        private var conversationListGeneration = 0L
        private val conversationRenamer = ConversationRenameCoordinator(dependencies.conversations)
        private var initializedRoute: ChatInitialization? = null
        private var foundationSettingsLoaded = false
        private var runStartGeneration = 0L
        private val ownsRunRecovery: (Long, Long) -> Boolean = { selection, run ->
            selection == selectionGeneration && run == runStartGeneration
        }
        private val visibleScreenOwners = mutableSetOf<String>()
        private val continuity =
            ConversationContinuity(
                viewModelScope,
                mutableState,
                dependencies.conversations,
                { visibleScreenOwners.isNotEmpty() },
                { loadConversations(false) },
                ::applyConversationDeletion,
            )
        private val runMetadata = ConversationRunMetadata(dependencies.runs, mutableState)

        private val approvalObserver = ChatApprovalObserver()
        private val reconcileObservedApproval: (RunRecovery?) -> Unit = { snapshot ->
            if (snapshot == null) {
                mutableState.update { it.withRunRecoveryRequired() }
            } else {
                val generation = selectionGeneration
                mutableState.update { it.withRecoveredRun(snapshot) }
                inspector?.experience?.recovered(snapshot)
                publishActiveConversation()
                if (snapshot.run.status.name in TERMINAL_STATUSES) {
                    finishRun()
                } else if (snapshot.pendingApproval == null) {
                    viewModelScope.launch { consumeEvents(snapshot.run.id, snapshot.latestSequence, generation) }
                }
            }
        }

        init {
            runMetadata.start(viewModelScope)
            viewModelScope.launch {
                state.observeTerminalRunRecovery { id -> recoverRunStatus(id, selectionGeneration, false) }
            }
            loadFoundation()
            voice.bind(viewModelScope, mutableState)
            recoverPendingRun()
            approvalObserver.observe(viewModelScope, state, dependencies.runs, reconcileObservedApproval)
            viewModelScope.launch {
                dependencies.speech.playbackActive.collect { active ->
                    if (!active) mutableState.update { it.copy(speakingMessageId = null) }
                }
            }
        }

        val onVoiceControl: (VoiceControlAction) -> Unit = { voice.control(viewModelScope, it) }
        val onVoiceReview: (VoiceReviewAction) -> Unit = { voice.review(viewModelScope, it) }
        val onHistoryReview: (VoiceReviewAction) -> Unit = { voice.reviewHistory(viewModelScope, it) }

        val closeVoiceHistory: () -> Unit = { voice.closeHistory() }

        fun onAction(action: ChatsAction) {
            voice.beforeNavigation(action, mutableState.value)
            if (action is ChatsAction.BeginImageDraft) {
                draftWriteJob?.cancel()
                restoredDraft = ChatDraft(null, "")
                mutableState.update { it.copy(isolatedDraft = true) }
                onAction(ChatsAction.Initialize("chat/new"))
                onAction(ChatsAction.UseImageForEdit(action.image))
                return
            }

            val reduction = ChatActionReducer.reduce(mutableState.value, action, restoredDraft)
            mutableState.value = reduction.state
            execute(reduction.command)
        }

        private fun execute(command: ChatCommand) {
            when (command) {
                ChatCommand.None -> Unit
                is ChatCommand.Local -> executeLocal(command)
                is ChatCommand.Remote -> executeRemote(command)
            }
        }

        private val executeLocal: (ChatCommand.Local) -> Unit = executeLocal@{ command ->
            when (command) {
                is ChatCommand.Local.Initialize -> {
                    val initialization = ChatInitialization(command.route, command.requestGeneration)

                    if (initializedRoute == initialization) return@executeLocal
                    initializedRoute = initialization

                    val launch = ChatLaunchParser.parse(command.route, command.deskPrompt)
                    val restore = savedState.restoreReadingPosition(launch)
                    if (restore != null && mutableState.value.selectedConversationId == null) {
                        selectConversation(restore.first, restoreAnchor = restore.second)
                        return@executeLocal
                    }
                    mutableState.update { it.copy(computerTarget = null) }

                    if (launch.newChat) {
                        approvalObserver.invalidate()
                        selectionGeneration += 1
                        mutableState.value = ChatActionReducer.newChat(mutableState.value, restoredDraft, launch)
                        assistantPolicy.load(viewModelScope, mutableState, launch.assistantId)
                        activeConversation.setActive(null)
                        runMetadata.show(null)
                        launch.computerId?.let { onAction(ChatsAction.ChooseComputer(ComputerTarget(null, it))) }
                    } else {
                        launch.conversationId?.let { conversationId ->
                            selectConversation(conversationId, recoverRun = launch.runId == null, sourceMessageId = launch.messageId)
                            launch.computerId?.let {
                                onAction(ChatsAction.ChooseComputer(ComputerTarget(conversationId, it, launch.workspaceId)))
                            }
                        }
                        launch.runId?.let { runId ->
                            val generation = selectionGeneration
                            mutableState.update { it.copy(activeRunId = runId, isSending = true) }
                            viewModelScope.launch {
                                runCatching { recoverStream(runId, generation) }
                                    .onFailure {
                                        if (it is CancellationException) throw it
                                        if (generation ==
                                            selectionGeneration
                                        ) {
                                            mutableState.showError(
                                                it,
                                                "The linked run could not recover. Check its status before sending again.",
                                            )
                                        }
                                    }
                            }
                        }
                    }
                }
                is ChatCommand.Local.PersistDraft -> {
                    restoredDraft = command.draft
                    draftWriteJob?.cancel()
                    if (mutableState.value.isolatedDraft) return@executeLocal
                    draftWriteJob =
                        viewModelScope.launch {
                            delay(DRAFT_WRITE_DELAY_MILLIS)
                            if (command.draft.text.isBlank()) dependencies.drafts.clear() else dependencies.drafts.write(command.draft)
                        }
                }
                is ChatCommand.Local.UpdateVisibility -> {
                    if (command.visible) {
                        visibleScreenOwners += command.ownerId
                    } else {
                        visibleScreenOwners -= command.ownerId
                    }
                    approvalObserver.setVisible(visibleScreenOwners.isNotEmpty())
                    publishActiveConversation()
                }
                ChatCommand.Local.ClearActiveConversation -> {
                    runMetadata.show(null)

                    approvalObserver.invalidate()
                    selectionGeneration += 1
                    activeConversation.setActive(null)
                }
            }
        }

        private val executeRemote: (ChatCommand.Remote) -> Unit = { command ->
            when (command) {
                is ChatCommand.Remote.History ->
                    continuity.handle(command.action, savedState) { id, anchor ->
                        selectConversation(id, sourceMessageId = anchor)
                    }
                ChatCommand.Remote.RefreshChatDefaults -> {
                    chatDefaultsJob?.cancel()
                    chatDefaultsJob = viewModelScope.launch { mutableState.loadChatDefaults(dependencies.conversations) }
                }
                ChatCommand.Remote.RefreshConversations -> {
                    if (!mutableState.value.isLoading) loadConversations()
                }
                ChatCommand.Remote.Refresh -> {
                    delegation.recover(viewModelScope, mutableState)
                    runMetadata.refresh(history = true)
                    loadConversations()
                    imageDiscovery.refresh(viewModelScope, imageCatalog, mutableState)
                    mutableState.value.selectedConversationId?.let(::loadMessages)
                }
                is ChatCommand.Remote.SelectConversation -> selectConversation(command.id)
                is ChatCommand.Remote.SelectAssistant -> assistantPolicy.load(viewModelScope, mutableState, command.id)
                is ChatCommand.Remote.ReviewVoiceSession -> {
                    if (!voice.openHistory(viewModelScope, command.sessionId, mutableState.value.selectedConversationId)) {
                        mutableState.update { it.copy(errorMessage = "End the active voice call before opening saved recordings.") }
                    }
                }
                ChatCommand.Remote.LoadImageCatalog -> imageDiscovery.refresh(viewModelScope, imageCatalog, mutableState)
                is ChatCommand.Remote.Send -> send(command.companion)
                is ChatCommand.Remote.Policy ->
                    viewModelScope.launch {
                        voice.beforePolicyChange(command.id)
                        mutableState.saveChatPolicy(dependencies.conversations, command)
                        loadConversations(showLoading = false)
                    }
                is ChatCommand.Remote.TeamPresets -> presets.request(viewModelScope, command.action.change)
                is ChatCommand.Remote.SetDelegation -> delegation.update(viewModelScope, mutableState, command.enabled, command.team)
                ChatCommand.Remote.DeleteConversation ->
                    mutableState.deleteConversation(viewModelScope, dependencies.conversations, ::applyConversationDeletion)
                ChatCommand.Remote.RenameConversation ->
                    conversationRenamer.rename(viewModelScope, mutableState) {
                        conversationListGeneration +=
                            1
                    }
                ChatCommand.Remote.CancelRun -> cancelRun()
                is ChatCommand.Remote.DecideApproval -> decideApproval(command.decision)
                ChatCommand.Remote.RecoverApproval -> retryApprovalRecovery()
                is ChatCommand.Remote.Voice -> {
                    voiceSessions.executeInlineVoice(command, mutableState.value, voice.supportsSubagents)?.let { error ->
                        mutableState.update { it.copy(errorMessage = error) }
                    }
                }
                is ChatCommand.Remote.Speech -> mutableState.executeSpeech(command, voice, dependencies, viewModelScope)
            }
        }

        private fun loadFoundation() {
            viewModelScope.launch {
                val draft = dependencies.drafts.read()

                if (!mutableState.value.isolatedDraft) {
                    restoredDraft = draft
                    if (draftWriteJob == null) mutableState.update { it.restoreSelectionDraft(draft) }
                }
            }
            viewModelScope.launch {
                dependencies.settings.settings.collect { value ->
                    val applyComposerDefaults = !foundationSettingsLoaded
                    foundationSettingsLoaded = true
                    mutableState.update { current ->
                        current.withComposerSettings(value, applyComposerDefaults)
                    }
                }
            }
            viewModelScope.launch {
                runCatching { dependencies.assistants.assistants() }.onSuccess { values ->
                    mutableState.update { it.copy(assistants = values) }
                }
            }
            viewModelScope.launch {
                userEvents.events.filter { it.family == "conversation" }.collect { event ->
                    event.deletedConversationId?.let(::applyConversationDeletion) ?: loadConversations(showLoading = false)
                }
            }
            loadConversations()
            imageDiscovery.refresh(viewModelScope, imageCatalog, mutableState)
        }

        private fun loadConversations(showLoading: Boolean = true) {
            val generation = ++conversationListGeneration
            // Background list refresh must not erase an image Run's terminal failure.
            mutableState.update { it.copy(isLoading = showLoading, conversationListError = null) }
            viewModelScope.launch {
                val policyRevision = delegation.revision
                runCatching { dependencies.conversations.conversations() }
                    .onSuccess { response ->
                        val values = delegation.reconcile(response, policyRevision)
                        if (generation == conversationListGeneration) {
                            mutableState.value.removedSelection(values)?.let(::applyConversationDeletion)
                            voice.onPoliciesRefreshed(mutableState.value.conversations, values)
                            mutableState.update { conversationListLoaded(it, values) }
                            continuity.onSummaries(values)
                        }
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        if (generation == conversationListGeneration) {
                            mutableState.update { it.copy(isLoading = false, conversationListError = "Unable to load conversations.") }
                        }
                    }
            }
        }

        private fun selectConversation(
            id: String,
            recoverRun: Boolean = true,
            sourceMessageId: String? = null,
            restoreAnchor: String? = null,
        ) {
            approvalObserver.invalidate()
            selectionGeneration += 1
            mutableState.update {
                delegation.restore(selectedConversationState(it, id, restoredDraft, sourceMessageId)).copy(restoreAnchor = restoreAnchor)
            }
            savedState[READING_CHAT] = id
            runMetadata.refresh(history = true)
            publishActiveConversation()
            loadMessages(id)
            if (recoverRun) recoverPendingRun(id)
        }

        private fun loadMessages(
            id: String,
            voiceAccepted: Boolean = false,
        ) {
            val generation = selectionGeneration
            ChatSubagentHistory(dependencies.runs).load(viewModelScope, mutableState, id) {
                generation == selectionGeneration && mutableState.value.selectedConversationId == id
            }
            if (voiceAccepted) continuity.admittedVoice(id, savedState) else continuity.refresh(id)
        }

        private val sendVoice: (ChatsUiState) -> Unit = send@{ snapshot ->
            snapshot.voiceMediaIssue?.let { issue ->
                mutableState.update { it.copy(errorMessage = issue) }
                return@send
            }
            val generation = selectionGeneration
            voice.sendText(viewModelScope, snapshot, onAccepted = {
                if (generation == selectionGeneration) {
                    if (mutableState.value.draft == snapshot.draft) onAction(ChatsAction.DraftChanged(""))
                    mutableState.update { it.withoutSentImages(snapshot) }
                    snapshot.selectedConversationId?.let { loadMessages(it, voiceAccepted = true) }
                }
            }, onFailure = {

                if (generation == selectionGeneration) {
                    mutableState.update {
                        it.copy(errorMessage = "Voice input was not confirmed. Check the conversation before sending again.")
                    }
                }
            })
        }

        private fun send(companion: CompanionSubmission?) {
            val snapshot = mutableState.value

            if (voice.acceptsText(snapshot)) {
                sendVoice(snapshot)
                return
            }

            if (snapshot.runWriteBlocked) return
            if (!snapshot.hasDraftContent) return
            if (snapshot.savedImages.size > snapshot.imageCatalog.maximumReferences) {
                mutableState.update { it.copy(errorMessage = "Remove images to meet this server's reference limit.") }
                return
            }

            val generation = selectionGeneration
            runStartGeneration += 1
            val startedAt = inspector?.experience?.beginTurn()
            mutableState.update { it.copy(isSending = true, errorMessage = null) }
            viewModelScope.launch {
                runCatching { submission.start(snapshot) { generation == selectionGeneration } }
                    .onSuccess { started ->
                        // A newly admitted run can already be in the background after a slow upload.
                        started.run?.let { companion?.admit(it, snapshot.draft.isNotBlank()) }
                        startedAt?.invoke(started.runId.takeIf { generation == selectionGeneration })
                        if (generation != selectionGeneration) return@onSuccess
                        val next = continuity.admitted(started, snapshot.draft, savedState)
                        restoredDraft = ChatDraft(next.selectedConversationId, next.draft)
                        runMetadata.refresh(started.runId)
                        publishActiveConversation()
                        submission.clearDraft(snapshot) { generation == selectionGeneration }

                        if (generation != selectionGeneration) return@onSuccess
                        consumeEvents(started.runId, null, generation)
                    }.onFailure { error ->
                        startedAt?.invoke(null)
                        if (generation == selectionGeneration) mutableState.showError(error, "The GAIA run could not start.")
                    }
            }
        }

        private suspend fun consumeEvents(
            runId: String,
            after: Long?,
            generation: Long,
        ) {
            val runGeneration = runStartGeneration
            val result =
                dependencies.runs.events(runId, after).observeRunEvents(mutableState, inspector?.experience) {
                    ownsRunRecovery(generation, runGeneration) && mutableState.value.activeRunId == runId
                }
            if (!ownsRunRecovery(generation, runGeneration)) return
            if (result.terminal) {
                finishRun()
            } else if (mutableState.value.executionPause == null && (result.interrupted || mutableState.value.pendingApproval == null)) {
                recoverRunStatus(runId, generation, false)
            }
        }

        private suspend fun recoverStream(
            runId: String,
            generation: Long,
            lookup: PendingRunLookup? = null,
            resumeEvents: Boolean = true,
            cancellationRequested: Boolean = false,
        ) {
            val recovery = ++recoveryGeneration
            val activeRun = mutableState.value.activeRunId
            val caughtUp = inspector?.experience?.recover(runId, activeRun, lookup)
            mutableState.update { it.copy(runReconnecting = true) }
            val runGeneration = runStartGeneration
            val snapshot =
                caughtUp.use {
                    val response = dependencies.runs.recovery(runId)
                    // A newer read or terminal event owns settlement. A late response cannot restore it.
                    if (!ownsRunRecovery(generation, runGeneration) ||
                        !mutableState.value.matchesRecoveryOwner(activeRun, recovery, recoveryGeneration)
                    ) {
                        return
                    }
                    require(response.run.id == runId) { "Run recovery identity did not match." }
                    if (!response.matches(lookup)) return
                    mutableState.update { delegation.restore(it.withRecoveredRun(response)).copy(runDiscoveryPending = false) }
                    inspector?.experience?.recovered(response)
                    caughtUp?.finish("caught_up")
                    response
                }
            runMetadata.onRecovery(snapshot.run, resumeEvents)
            publishActiveConversation()
            if (snapshot.run.status.name in TERMINAL_STATUSES) {
                finishRun()
            } else if (cancellationRequested || mutableState.value.canResume(snapshot)) {
                if (resumeEvents) {
                    consumeEvents(
                        runId,
                        snapshot.latestSequence,
                        generation,
                    )
                } else {
                    mutableState.update { it.withRunRecoveryRequired() }
                }
            }
        }

        private fun finishRun() {
            recoveryGeneration += 1
            runMetadata.refresh(mutableState.value.presentationRunId)
            val conversationId = mutableState.value.selectedConversationId
            mutableState.update {
                it.copy(
                    isSending = false,
                    executionPause = null,
                    activeRunId = null,
                    pendingApproval = null,
                    approvalRecoveryRequired = false,
                    lastSequence = null,
                )
            }
            conversationId?.let(::loadMessages)
            loadConversations(showLoading = false)
        }

        private fun recoverPendingRun(expectedConversationId: String? = null) {
            val generation = selectionGeneration
            val runGeneration = runStartGeneration
            mutableState.update { it.copy(runDiscoveryPending = true, runDiscoveryFailed = false, errorMessage = null) }
            viewModelScope.launch {
                discoverPendingRun(
                    dependencies.runs,
                    mutableState,
                    expectedConversationId,
                    { ownsRunRecovery(generation, runGeneration) },
                ) { lookup ->
                    recoverStream(lookup.runId, generation, lookup)
                }
            }
        }

        private fun stillSelected(
            runId: String,
            generation: Long,
        ): Boolean = generation == selectionGeneration && mutableState.value.activeRunId == runId

        private fun cancelRun() {
            if (submission.cancelUpload()) return
            val runId = mutableState.value.activeRunId ?: return
            val paused = mutableState.value.executionPause != null
            mutableState.update { it.withRunEventMetadata("run.cancel_requested", null) }
            val generation = selectionGeneration
            viewModelScope.launch {
                runCatching {
                    dependencies.cancelActiveRun(runId, paused)
                    if (!stillSelected(runId, generation)) return@runCatching
                    if (paused) recoverStream(runId, generation, cancellationRequested = true) else finishRun()
                }.onFailure {
                    if (it is CancellationException) throw it
                    if (generation == selectionGeneration) mutableState.showError(it, "The run could not be cancelled.")
                }
            }
        }

        private fun decideApproval(decision: ChatsAction.DecideApproval) {
            val approved = decision.approved
            val snapshot = mutableState.value
            val (runId, approvalId) = snapshot.approvalTarget(decision) ?: return
            if (approved) inspector?.experience?.approving(runId, approvalId)
            val generation = selectionGeneration
            approvalObserver.invalidate()
            mutableState.update { it.copy(approvalSubmitting = true) }
            viewModelScope.launch {
                runCatching {
                    if (approved) dependencies.runs.approve(runId, approvalId) else dependencies.runs.reject(runId, approvalId)
                    if (!stillSelected(runId, generation)) return@runCatching
                    mutableState.update { it.copy(pendingApproval = null, isSending = approved) }
                    if (approved) consumeEvents(runId, snapshot.lastSequence, generation) else finishRun()
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    recoverRunStatus(runId, generation, true)
                }

                if (generation == selectionGeneration) mutableState.update { it.copy(approvalSubmitting = false) }
            }
        }

        private val recoverRunStatus: suspend (String, Long, Boolean) -> Unit = { runId, generation, resumeEvents ->
            if (stillSelected(runId, generation)) {
                // Read authoritative state after an uncertain acknowledgment; never resubmit the decision.
                runCatching { recoverStream(runId, generation, resumeEvents = resumeEvents) }.onFailure { error ->
                    if (error is CancellationException) throw error
                    if (stillSelected(runId, generation)) {
                        mutableState.update {
                            it.copy(
                                pendingApproval = null,
                                isSending = false,
                                approvalRecoveryRequired = true,
                                errorMessage =
                                    "Run status is uncertain. Recover its status before continuing; " +
                                        "no tool action was resubmitted.",
                            )
                        }
                    }
                }
            }
        }

        private val retryApprovalRecovery: () -> Unit = recover@{
            val snapshot = mutableState.value
            if (snapshot.runDiscoveryFailed) {
                recoverPendingRun(snapshot.selectedConversationId)
                return@recover
            }
            val runId = snapshot.activeRunId ?: return@recover

            if (!snapshot.needsRunRecovery || snapshot.approvalSubmitting) return@recover

            val generation = selectionGeneration
            mutableState.update { it.copy(approvalSubmitting = true) }
            viewModelScope.launch {
                try {
                    recoverRunStatus(runId, generation, true)
                } finally {
                    if (generation == selectionGeneration) mutableState.update { it.copy(approvalSubmitting = false) }
                }
            }
        }

        private fun applyConversationDeletion(id: String) {
            val current = mutableState.value
            if (current.selectedConversationId != id && current.conversations.none { it.id == id } && current.deleteCandidate?.id != id) {
                // A replay during initial loading must not cancel the only list request.
                loadConversations(showLoading = false)
                return
            }
            // A refresh started before deletion must not restore its stale row.
            conversationListGeneration += 1
            if (mutableState.value.selectedConversationId == id) {
                approvalObserver.invalidate()
                selectionGeneration += 1
                activeConversation.setActive(null)
            }
            mutableState.update { state -> deletedConversationState(state, id).copy(isLoading = false) }
        }

        override fun onCleared() {
            activeConversation.setActive(null)
            super.onCleared()
        }

        private fun publishActiveConversation() {
            inspector?.visible = visibleScreenOwners.isNotEmpty()
            val visibleConversationId = mutableState.value.visibleConversationId(visibleScreenOwners.isNotEmpty())
            activeConversation.setActive(visibleConversationId)
            runMetadata.show(visibleConversationId)
        }

        private companion object {
            const val DRAFT_WRITE_DELAY_MILLIS = 350L
            val TERMINAL_STATUSES = setOf("COMPLETED", "FAILED", "CANCELLED")
        }
    }

private fun ChatsUiState.canResume(snapshot: RunRecovery): Boolean = snapshot.pendingApproval == null && executionPause == null

private fun MutableStateFlow<ChatsUiState>.speakMessage(
    id: String,
    voice: ChatVoiceCoordinator,
    dependencies: ChatDependencies,
    viewModelScope: CoroutineScope,
) {
    val snapshot = value
    val message = snapshot.messages.firstOrNull { it.id == id } ?: return

    if (message.voice?.kind == "spoken") {
        voice.entryPlayback?.play(viewModelScope, message)
        return
    }

    val text =
        message.content
            .filter { it.type == "text" }
            .mapNotNull { it.text?.trim()?.takeIf(String::isNotBlank) }
            .joinToString("\n")
    val configuredVoice = snapshot.speechVoice.trim()

    if (text.isBlank() || configuredVoice.isBlank()) {
        update {
            it.copy(errorMessage = "Choose a default speech voice in Settings before playing message speech.")
        }

        return
    }

    val provider = configuredVoice.substringBefore(':', "openai")
    val voiceName = configuredVoice.substringAfter(':', configuredVoice)
    viewModelScope.launch {
        update { it.copy(speakingMessageId = id, errorMessage = null) }
        runCatching {
            dependencies.speech.speak(
                text = text,
                voiceName = voiceName,
                provider = provider,
                model = null,
                instructions = null,
            )
        }.onFailure { error -> showError(error, "Message speech is unavailable.") }
    }
}

internal const val READING_CHAT = "chat.reading.id"
internal const val READING_ANCHOR = "chat.reading.message"

private fun SavedStateHandle.restoreReadingPosition(launch: ChatLaunch): Pair<String, String?>? {
    val id = get<String>(READING_CHAT) ?: return null
    if (launch.newChat || launch.runId != null || launch.messageId != null) return null
    if (launch.conversationId != null && launch.conversationId != id) return null
    return id to get(READING_ANCHOR)
}

private fun ChatsUiState.restoreSelectionDraft(saved: ChatDraft): ChatsUiState =
    if (selectedConversationId != null && selectedConversationId == saved.conversationId && draft.isEmpty()) {
        copy(draft = saved.text)
    } else {
        this
    }

private data class ChatInitialization(
    val route: String?,
    val requestGeneration: Long,
)

internal fun VoiceSessions.startInlineVoice(
    snapshot: ChatsUiState,
    supportsSubagents: Boolean = false,
): Boolean {
    val conversationId = snapshot.selectedConversationId ?: return false
    if (snapshot.savingFreshId == conversationId) return false
    val model = snapshot.voiceModel()
    start(
        VoiceSessionConfiguration(
            provider = model?.provider ?: snapshot.realtimeProvider,
            mode = VoiceSessionMode.Inline,
            conversationId = conversationId,
            model = model?.providerModel ?: snapshot.realtimeModel.takeIf(String::isNotBlank),
            voice =
                snapshot.realtimeVoice.takeIf { value -> model?.voices?.any { it.id == value } != false && value.isNotBlank() }
                    ?: model?.defaultVoice,
            instructions = snapshot.instructions.takeIf(String::isNotBlank),
            catalogModelId = model?.id.takeIf { model?.isLive == true },
            runtime = model?.runtime ?: "realtime",
            delegationMode = snapshot.voiceDelegationMode,
            toolNames = snapshot.selectedToolFunctions.filterNot(::reservedChatTool).voiceTools(snapshot.fresh),
            supportsSubagents = supportsSubagents,
            supportsAgentTeams = supportsSubagents && snapshot.agentTeam != null,
        ),
    )

    return true
}

private fun VoiceSessions.executeInlineVoice(
    command: ChatCommand.Remote.Voice,
    state: ChatsUiState,
    childReviewAvailable: Boolean,
): String? =
    when (command) {
        is ChatCommand.Remote.StartInlineVoice ->
            if (startInlineVoice(
                    state,
                    command.supportsSubagents && childReviewAvailable,
                )
            ) {
                null
            } else {
                if (state.savingFreshId !=
                    null
                ) {
                    "Wait for chat settings to save."
                } else {
                    "Start the conversation before opening an inline call."
                }
            }
        ChatCommand.Remote.StopInlineVoice -> {
            stop()
            null
        }
    }

private fun selectedConversationState(
    state: ChatsUiState,
    id: String,
    draft: ChatDraft,
    sourceMessageId: String?,
): ChatsUiState {
    val summary = state.conversations.firstOrNull { it.id == id }

    return state.copy(
        selectedConversationId = id,
        sourceMessageId = sourceMessageId,
        selectedAssistantId = summary?.assistantId,
        selectedProjectId = summary?.projectId,
        assistantDelegationEnabled = null,
        assistantPolicyLoading = false,
        fresh = summary?.fresh,
        workUpdates = summary?.workUpdates,
        delegationEnabled = summary?.delegationEnabled,
        agentTeam = summary?.agentTeam,
        delegationSaving = false,
        delegationRecoveryRequired = false,
        selectedModel = summary?.model ?: state.selectedModel,
        instructions = summary?.instructions.orEmpty(),
        reasoningEffort = summary?.reasoningEffort,
        reasoningEffortOverridden = false,
        configurationEdited = false,
        messages = emptyList(),
        window = TranscriptWindow(),
        preview = null,
        presentationAliases = emptyMap(),
        pendingTriggerId = null,
        runs = emptyList(),
        interactiveRequested = false,
        draft = draft.takeIf { it.conversationId == id }?.text.orEmpty(),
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
        streamedSources = emptyList(),
        reasoning = "",
        showConversationList = false,
        isLoadingMessages = true,
        errorMessage = null,
    )
}

internal fun optimisticRunState(
    state: ChatsUiState,
    started: ChatRunStart,
    submittedDraft: String = state.draft,
): ChatsUiState {
    val retained = if (state.selectedConversationId == started.conversation.id) state.retainStreamedResult() else state
    val userMessage =
        ConversationMessage(
            id = started.triggerMessageId ?: "local:${UUID.randomUUID()}",
            sequence = null,
            role = "user",
            name = null,
            content = started.content,
            timestamp = null,
            conversationId = started.conversation.id,
        )
    val conversations =
        if (state.conversations.any { it.id == started.conversation.id }) {
            state.conversations
        } else {
            listOf(started.conversation) + state.conversations
        }
    return retained.copy(
        conversations = conversations,
        messages = retained.messages + userMessage,
        pendingTriggerId = userMessage.id,
        runs = retained.runs + (started.run ?: Run(started.runId, started.conversation.id, RunStatus.QUEUED)),
        selectedConversationId = started.conversation.id,
        selectedAssistantId = started.conversation.assistantId,
        selectedProjectId = started.conversation.projectId,
        fresh = started.conversation.fresh,
        workUpdates = started.conversation.workUpdates,
        delegationEnabled = started.conversation.delegationEnabled,
        agentTeam = started.conversation.agentTeam,
        assistantDelegationEnabled = null,
        assistantPolicyLoading = false,
        activeRunId = started.runId,
        executionPause = null,
        presentationRunId = started.runId,
        resultMessageId = null,
        // An upload can take minutes. Clear only the draft that was actually submitted.
        interactiveRequested = false,
        draft = state.draft.takeUnless { it == submittedDraft }.orEmpty(),
        attachments = emptyList(),
        videoReview = MediaReviewDraft(),
        audioReview = MediaReviewDraft(),
        uploadProgress = null,
        savedImages = emptyList(),
        streamedContent = emptyList(),
        streamedWebSources = null,
        streamedSources = emptyList(),
        reasoning = "",
        isSending = true,
        lastSequence = null,
        errorMessage = null,
    )
}

private fun MutableStateFlow<ChatsUiState>.deleteConversation(
    scope: CoroutineScope,
    conversations: ConversationRepository,
    onDeleted: (String) -> Unit,
) {
    val candidate = value.deleteCandidate ?: return
    scope.launch {
        runCatching { conversations.delete(candidate.id) }
            .onSuccess { onDeleted(candidate.id) }
            .onFailure { error ->
                if (error is CancellationException) throw error
                update {
                    if (it.deleteCandidate != candidate) return@update it
                    it.copy(
                        deleteCandidate = null,
                        conversationListError = "The conversation could not be deleted. Refresh and try again.",
                    )
                }
            }
    }
}

private fun deletedConversationState(
    state: ChatsUiState,
    id: String,
): ChatsUiState =
    state.copy(
        conversations = state.conversations.filterNot { it.id == id },
        selectedConversationId = state.selectedConversationId.takeUnless { it == id },
        messages = if (state.selectedConversationId == id) emptyList() else state.messages,
        preview = state.preview?.takeUnless { it.source.conversationId == id || state.selectedConversationId == id },
        window = if (state.selectedConversationId == id) TranscriptWindow() else state.window,
        showConversationList = state.showConversationList || state.selectedConversationId == id,
        deleteCandidate = state.deleteCandidate?.takeUnless { it.id == id },
    )

internal fun MutableStateFlow<ChatsUiState>.showError(
    error: Throwable,
    fallback: String,
) {
    update {
        it.copy(
            isLoading = false,
            isLoadingMessages = false,
            isSending = false,
            errorMessage = error.message ?: fallback,
        )
    }
}

internal fun ChatsUiState.voiceModel(): VoiceModel? =
    resolveVoiceModel(voiceModels, realtimeProvider, realtimeModel, voiceDefaultModels[realtimeProvider])

private fun ChatsUiState.withoutSentImages(sent: ChatsUiState) =
    copy(
        attachments = attachments.filterNot { image -> sent.attachments.any { it.id == image.id } },
        savedImages = savedImages.filterNot { image -> sent.savedImages.any { it.mediaId == image.mediaId } },
    )

private fun MutableStateFlow<ChatsUiState>.executeSpeech(
    command: ChatCommand.Remote.Speech,
    voice: ChatVoiceCoordinator,
    dependencies: ChatDependencies,
    viewModelScope: CoroutineScope,
) {
    when (command) {
        is ChatCommand.Remote.SpeakMessage -> speakMessage(command.id, voice, dependencies, viewModelScope)
        ChatCommand.Remote.StopSpeech -> {
            voice.entryPlayback?.stop()
            viewModelScope.launch { dependencies.speech.stop() }
        }
    }
}

private suspend fun ChatDependencies.cancelActiveRun(
    runId: String,
    paused: Boolean,
) {
    if (paused) runs.requestCancellation(runId) else runs.cancel(runId)
}
