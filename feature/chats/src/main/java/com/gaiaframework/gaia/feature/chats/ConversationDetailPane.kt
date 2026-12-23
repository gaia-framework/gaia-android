package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaMark
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.ImageToolPolicy
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.ChatTimelineViewport
import com.gaiaframework.gaia.core.ui.DeskShortcut
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.GaiaMessageInput
import com.gaiaframework.gaia.core.ui.LocalOpenToolSettings
import com.gaiaframework.gaia.core.ui.MessageInputActions
import com.gaiaframework.gaia.core.ui.ReasoningDetails
import com.gaiaframework.gaia.core.ui.SavedImageCard
import com.gaiaframework.gaia.core.ui.companion.CompanionConversation
import com.gaiaframework.gaia.core.ui.companion.activeCompanionRun
import com.gaiaframework.gaia.core.ui.companion.rememberCompanionSubmission
import com.gaiaframework.gaia.core.ui.voice.CallVoicePicker
import com.gaiaframework.gaia.core.ui.voice.LiveDelegationPicker
import com.gaiaframework.gaia.core.ui.voice.LiveModelHint
import com.gaiaframework.gaia.feature.chats.answers.AnswerTranscript
import com.gaiaframework.gaia.feature.chats.answers.LocalAnswerActions
import com.gaiaframework.gaia.feature.chats.answers.LocalTranscript
import com.gaiaframework.gaia.feature.chats.answers.answerActions

private fun VoiceSessionState.activeForConversation(selectedId: String?): Boolean =
    selectedId != null &&
        conversationId == selectedId &&
        connection !in setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)

@Composable
@Suppress("LongParameterList") // Link and desktop navigation stay separate from chat actions owned by the ViewModel.
internal fun ConversationDetailPane(
    state: ChatsUiState,
    voice: ChatVoicePanelBinding,
    attachments: ChatAttachmentLaunchers,
    onOpenLink: (String) -> Unit,
    onAction: (ChatsAction) -> Unit,
    onOpenDesktop: ((String) -> Unit)? = null,
    onOpenIdentity: ((String?, String?) -> Unit)? = null,
) {
    var latestRequest by rememberSaveable(state.selectedConversationId) { mutableStateOf(0) }
    val voiceSession = voice.session
    val callActive = voiceSession.activeForConversation(state.selectedConversationId)
    var showConfiguration by rememberSaveable { mutableStateOf(false) }
    var showVoiceConfiguration by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        ChatDetailHeader(state, voice, { showVoiceConfiguration = true }, { showConfiguration = true }, onAction)
        ConversationVoice(voice, state)
        HorizontalDivider()
        val acceptedVoiceParents =
            voice.review.subagents
                .filterValues { it.workers.isNotEmpty() }
                .keys
                .takeIf { voiceSession.conversationId == state.selectedConversationId }
                .orEmpty()
        ConversationTimeline(
            state.copy(delegatedParentIds = state.delegatedParentIds + acceptedVoiceParents),
            latestRequest,
            onOpenLink,
            onAction,
            Modifier.weight(1f),
        )
        val live = callActive && voiceSession.live
        if (!live || voiceSession.textContext) {
            ChatComposer(state, attachments, onOpenDesktop, live) { action ->
                if (action is ChatsAction.Send) latestRequest++
                onAction(action)
            }
        }
    }

    ChatSourcePreview(state, callActive, onAction)
    if (showConfiguration) {
        LaunchedEffect(state.selectedConversationId) {
            if (state.selectedConversationId == null) onAction(ChatsAction.RefreshChatDefaults)
        }
        ChatConfigurationDialog(
            state,
            onDismiss = { showConfiguration = false },
            onAction = onAction,
            onOpenIdentity = onOpenIdentity,
            callActive = callActive,
        )
    }

    if (showVoiceConfiguration) {
        InlineVoiceConfiguration(
            state,
            onAction,
            onDismiss = { showVoiceConfiguration = false },
            onStart = {
                showVoiceConfiguration = false
                attachments.openVoice()
            },
        )
    }
}

@Composable
fun InlineVoiceConfiguration(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
    onDismiss: () -> Unit,
    onStart: () -> Unit,
) {
    val selected = state.voiceModel()
    val selectedVoice =
        state.realtimeVoice.takeIf { value -> selected?.voices?.any { it.id == value } == true }
            ?: selected?.defaultVoice.orEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gaia_chats_voice_call)) },
        text = {
            GaiaDialogContent {
                GaiaChoicePicker(
                    "Call model",
                    selected?.id.orEmpty(),
                    state.voiceModels.map { GaiaChoice(it.id, it.displayName, "${it.provider} · ${it.providerModel}") },
                ) { onAction(ChatsAction.SelectVoiceModel(it)) }
                CallVoicePicker(selected, selectedVoice) { onAction(ChatsAction.SelectVoice(it)) }
                LiveDelegationPicker(selected, state.voiceDelegationMode) { onAction(ChatsAction.SelectVoiceDelegation(it)) }
                LiveModelHint(selected)
            }
        },
        confirmButton = {
            Button(onClick = onStart, enabled = selected != null || state.voiceModels.isEmpty()) {
                Text(stringResource(R.string.gaia_chats_start_call))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_chats_cancel)) } },
    )
}

@Composable
fun ConversationTimeline(
    state: ChatsUiState,
    latestRequest: Int,
    onOpenLink: (String) -> Unit,
    onAction: (ChatsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    CompanionConversation(
        state.selectedConversationId,
        state.runs,
        state.activeRunId,
        state.pendingApproval != null,
        state.usingTool(),
    )
    val companionRun = activeCompanionRun(state.selectedConversationId)
    val savedRows = remember(state.messages, state.presentationAliases) { state.persistedRows() }
    val rows =
        remember(
            savedRows,
            state.streamedContent,
            state.streamedWebSources,
            state.streamedSources,
            state.presentationRunId,
            state.activeRunId,
            state.resultMessageId,
        ) { state.timeline(savedRows) }
    val citedIndex = rows.citedIndex(state.sourceMessageId)
    val transcript = remember(rows, state.selectedConversationId) { AnswerTranscript(rows, state.selectedConversationId) }
    val navigation = remember(state.selectedConversationId, state.sourceMessageId) { AnswerNavigation() }
    val actions = state.answerActions(onAction, navigation::jump)
    val fallback = state.initialPosition(rows, latestRequest)
    val position = navigation.position(rows, fallback)
    val offset = if (state.window.older != null) 1 else 0
    val inspectable = LocalInspector.current != null
    CompositionLocalProvider(LocalTranscript provides transcript, LocalAnswerActions provides actions) {
        ChatTimelineViewport(
            conversationKey = state.selectedConversationId,
            ready = !state.isLoadingMessages,
            position = position.offsetForWindow(offset, state.timelineObserver(rows, onAction)),
            modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        ) {
            if (state.isLoadingMessages) item { LoadingMessages() }
            if (state.showIntroduction) {
                item { NewChatIntro(state) }
            }

            if (state.window.older != null) pageControl(state.window, TranscriptDirection.Older, onAction)
            messageItems(state, rows, state.statusAnchors(rows, companionRun, inspectable), onOpenLink, onAction)
            pageFooter(state.window, onAction)
            missingCitation(state, citedIndex)

            val unanchored = state.unanchoredSubagentParents(rows = rows)
            items(unanchored.size, key = { "unanchored-subagents:${unanchored[it]}" }) { index ->
                UnanchoredSubagentActivity(state, unanchored[index], onOpenLink)
            }

            if (state.showReasoning && state.reasoning.isNotBlank()) {
                item(key = "transient-reasoning") {
                    key(state.selectedConversationId, state.presentationRunId ?: state.activeRunId) {
                        ReasoningDetails(state.reasoning, onOpenLink)
                    }
                }
            }
            runStatusItems(state, onAction)
        }
    }
}

private fun LazyListScope.messageItems(
    state: ChatsUiState,
    rows: List<ChatTimelineRow>,
    anchors: RunStatusAnchors,
    onOpenLink: (String) -> Unit,
    onAction: (ChatsAction) -> Unit,
) {
    items(rows.size, key = { rows[it].key }) { index ->
        val run = anchors.rows[rows[index].key]
        Column(Modifier.padding(top = if (run == null) 4.dp else 0.dp)) {
            CitationLabel(state.sourceMessageId, rows[index].message.id)
            run?.let {
                InspectableRunStatus(
                    it,
                    hasReply = state.inspectionRunId(rows[index].message) == it.id,
                    approval = state.pendingApproval != null && it.id == state.activeRunId,
                    reconnecting = state.runReconnecting && it.id == state.activeRunId,
                )
            }
            ChatMessageCard(rows[index].message, state, onOpenLink, onAction)
        }
    }
    anchors.unanchored.forEach { run ->
        item(key = "run-status:${run.id}") {
            InspectableRunStatus(
                run,
                hasReply = false,
                approval = state.pendingApproval != null && run.id == state.activeRunId,
                reconnecting = state.runReconnecting && run.id == state.activeRunId,
            )
        }
    }
}

private fun LazyListScope.runStatusItems(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    if (state.runDiscoveryPending) item { Text("Checking conversation run status…") }
    state.pendingApproval?.let { approval ->
        val runId = state.activeRunId ?: return@let
        item {
            key(runId, approval) {
                RunApprovalCard(
                    approval = approval,
                    modifier = onVisibleDraw { it.approvalDisplayed(approval.approvalRequestId) },
                    submitting = state.approvalSubmitting,
                    onApprove = { onAction(ChatsAction.DecideApproval(runId, approval, approved = true, schedules = it)) },
                    onReject = { onAction(ChatsAction.DecideApproval(runId, approval, approved = false)) },
                )
            }
        }
    }
    state.executionPause?.let { pause -> item { Text(pause.notice, style = MaterialTheme.typography.bodyMedium) } }
    if (state.needsRunRecovery) {
        item {
            Button(onClick = { onAction(ChatsAction.RecoverApproval) }, enabled = !state.approvalSubmitting) {
                Text(
                    if (state.approvalSubmitting) {
                        stringResource(
                            R.string.gaia_chats_checking_run_status,
                        )
                    } else {
                        stringResource(R.string.gaia_chats_recover_run_status)
                    },
                )
            }
        }
    }
    state.errorMessage?.let { message -> item { ChatError(message, onAction) } }
    state.subagentHistoryError?.let { message ->
        item {
            Text(message, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { onAction(ChatsAction.Refresh) }) { Text("Retry subagent history") }
        }
    }
}

@Composable
private fun ChatDetailHeader(
    state: ChatsUiState,
    voice: ChatVoicePanelBinding,
    startVoice: () -> Unit,
    openConfiguration: () -> Unit,
    onAction: (ChatsAction) -> Unit,
) {
    val voiceSession = voice.session
    val onCallHistory = voice.onOpenHistory
    val title = state.conversations.firstOrNull { it.id == state.selectedConversationId }?.title ?: "New chat"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        GaiaIconButton(stringResource(R.string.gaia_chats_back_to_chats), Icons.AutoMirrored.Outlined.ArrowBack, {
            onAction(ChatsAction.BackToList)
        })
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                state.selectedModel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        InspectConversationAction(state.selectedConversationId)
        GaiaIconButton(
            stringResource(R.string.gaia_chats_call_history),
            Icons.Outlined.History,
            { onCallHistory?.invoke() },
            enabled =
                onCallHistory != null,
        )
        if (voiceSession.connection in setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)) {
            GaiaIconButton(
                stringResource(R.string.gaia_chats_voice_call),
                Icons.Outlined.Call,
                startVoice,
                enabled =
                    state.selectedConversationId != null,
            )
        } else {
            IconButton(onClick = { onAction(ChatsAction.StopInlineVoice) }) {
                Icon(Icons.Outlined.CallEnd, contentDescription = "End voice", tint = MaterialTheme.colorScheme.error)
            }
        }
        GaiaIconButton(stringResource(R.string.gaia_chats_chat_options), Icons.Outlined.Tune, openConfiguration)
    }
}

@Composable
private fun NewChatIntro(state: ChatsUiState) {
    val assistant = state.assistants.firstOrNull { it.id == state.selectedAssistantId }
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GaiaMark(Modifier.size(40.dp))
                Text(
                    stringResource(R.string.gaia_chats_ask_gaia),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Text(
                assistant?.let { "Chatting with ${it.name}" }
                    ?: stringResource(state.attachmentHint()),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LoadingMessages() {
    Row(
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    ) { CircularProgressIndicator() }
}

@Composable
private fun ChatComposer(
    state: ChatsUiState,
    attachments: ChatAttachmentLaunchers,
    onOpenDesktop: ((String) -> Unit)?,
    live: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    val focus = remember { FocusRequester() }
    val capture = rememberCompanionSubmission()
    LaunchedEffect(state.imageSelectionVersion) { if (state.imageSelectionVersion > 0) focus.requestFocus() }
    Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val issue = if (live) state.voiceMediaIssue else state.mediaIssue
        ChatAttachmentTray(state, issue, attachments.files.importing, live, onAction)
        if (!live && state.showInteractiveRequest) {
            FilterChip(
                selected = state.interactiveRequested,
                onClick = { onAction(ChatsAction.ToggleInteractive) },
                enabled = !state.isSending,
                label = { Text(if (state.interactiveRequested) "Interactive · next reply" else "Interactive") },
            )
        }
        val allowRecording = !live && state.acceptsInput("audio")
        key(state.selectedConversationId) {
            ComputerPicker(
                state,
                { onAction(ChatsAction.ChooseComputer(it)) },
                onOpenDesktop,
            ) { chooseComputer, openDesktop ->
                GaiaMessageInput(
                    state =
                        state.messageInputState(issue, attachments.files.importing),
                    actions =
                        MessageInputActions(
                            onTextChanged = { onAction(ChatsAction.DraftChanged(it)) },
                            onSubmit = {
                                onAction(
                                    if (state.hasCancellableRun
                                    ) {
                                        ChatsAction.CancelRun
                                    } else {
                                        ChatsAction.Send(capture())
                                    },
                                )
                            },
                            onPhotos = attachments.files.photos,
                            onVideo = attachments.files.videos.takeIf { !live && state.acceptsInput("video") },
                            onAudio = attachments.files.audio.takeIf { allowRecording },
                            onRecord = attachments.files.record.takeIf { allowRecording },
                            onCamera = attachments.openCamera,
                            onChooseComputer = chooseComputer,
                            onOpenDesktop = openDesktop,
                        ),
                    inputModifier = Modifier.focusRequester(focus),
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.ChatAttachmentTray(
    state: ChatsUiState,
    issue: String?,
    importing: Boolean,
    live: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    val hasMedia = state.attachments.isNotEmpty() || state.savedImages.isNotEmpty()
    if (!hasMedia && issue == null && !importing) return
    val scroll = rememberScrollState()
    LaunchedEffect(issue, state.uploadingMedia) { scroll.scrollTo(0) }

    // Keep the input and send/stop button reachable when the keyboard shortens the viewport.
    Column(
        modifier = Modifier.weight(1f, fill = false).heightIn(max = 256.dp).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AttachmentStatus(state, issue, importing, live)
        DraftMediaOptions(state, live, onAction)
        SavedImageSelections(state, onAction)
    }
}

@Composable
private fun ChatError(
    message: String,
    onAction: (ChatsAction) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) {
            Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
            TextButton(onClick = { onAction(ChatsAction.ClearError) }) { Text(stringResource(R.string.gaia_chats_dismiss)) }
        }
    }
}

@Composable
internal fun ChatConfigurationDialog(
    state: ChatsUiState,
    onDismiss: () -> Unit,
    callActive: Boolean = false,
    onOpenIdentity: ((String?, String?) -> Unit)? = null,
    onAction: (ChatsAction) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gaia_chats_chat_options)) },
        text = {
            GaiaDialogContent {
                ConversationSubagentsOption(onDismiss)
                DeskShortcut(beforeOpen = onDismiss)
                ChatModelOptions(state, onAction)
                val efforts = state.allowedReasoningEfforts()
                if (efforts.isNotEmpty()) {
                    GaiaChoicePicker(
                        stringResource(R.string.gaia_chats_reasoning_effort),
                        state.reasoningEffort?.takeIf { it in efforts }.orEmpty(),
                        listOf(GaiaChoice("", stringResource(R.string.gaia_chats_default_effort))) +
                            efforts.map { GaiaChoice(it, it.replaceFirstChar(Char::titlecase)) },
                    ) { onAction(ChatsAction.SelectReasoningEffort(it.ifEmpty { null })) }
                    Text(stringResource(R.string.gaia_chats_reasoning_effort_hint), style = MaterialTheme.typography.bodySmall)
                }
                GaiaExpandableTextField(
                    value = state.instructions,
                    onValueChange = { onAction(ChatsAction.InstructionsChanged(it)) },
                    label = stringResource(R.string.gaia_chats_instructions),
                )
                if (onOpenIdentity != null) {
                    Text("Assistant", style = MaterialTheme.typography.labelLarge)
                    IdentityShortcut(state, onDismiss, onOpenIdentity)
                }
                ChatMemoryOptions(state, callActive, onAction)
                ChatDelegationOption(state, onAction)
                Text(
                    "GAIA may delegate work to child tasks. Each child keeps its own history and approvals.",
                    style = MaterialTheme.typography.bodySmall,
                )

                if (state.selectedConversationId == null) {
                    AssistantChoices(state.assistants, state.selectedAssistantId, onAction)
                } else {
                    Text(
                        stringResource(R.string.gaia_chats_choose_an_assistant_when_starting_a_new_chat),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_chats_done)) } },
    )
}

@Composable
private fun IdentityShortcut(
    state: ChatsUiState,
    dismiss: () -> Unit,
    open: (String?, String?) -> Unit,
) {
    val assistant = state.assistants.firstOrNull { it.id == state.selectedAssistantId }
    val name = assistant?.name ?: if (state.selectedAssistantId == null) "GAIA" else "Assistant"
    TextButton(onClick = {
        dismiss()
        open(state.selectedAssistantId, state.selectedProjectId)
    }) { Text("View $name identity") }
    if (state.fresh == true) Text("This Fresh chat does not use or contribute to the journal.")
}

@Composable
private fun ChatDelegationOption(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    if (state.delegationRecoveryRequired) {
        Text("Delegation permission is unconfirmed.")
        TextButton(onClick = { onAction(ChatsAction.Refresh) }) { Text("Recover delegation settings") }
    } else if (state.assistantPolicyUnresolved) {
        Text(if (state.assistantPolicyLoading) "Loading assistant permission…" else "Assistant permission unavailable.")
        if (!state.assistantPolicyLoading) {
            TextButton(onClick = {
                onAction(ChatsAction.SelectAssistant(state.selectedAssistantId))
            }) { Text("Retry assistant settings") }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Allow delegation", modifier = Modifier.weight(1f))
            Switch(
                modifier = Modifier.semantics { contentDescription = "Allow delegation" },
                checked = state.delegationEnabled ?: (state.assistantDelegationEnabled == true),
                onCheckedChange = { onAction(ChatsAction.DelegationChanged(it)) },
                enabled = !state.isSending && !state.delegationSaving,
            )
        }
    }
}

@Composable
private fun AssistantChoices(
    assistants: List<Assistant>,
    selectedId: String?,
    onAction: (ChatsAction) -> Unit,
) {
    GaiaChoicePicker(
        "Assistant",
        selectedId.orEmpty(),
        listOf(GaiaChoice("", "No assistant")) + assistants.map { GaiaChoice(it.id, it.name) },
    ) { onAction(ChatsAction.SelectAssistant(it.ifEmpty { null })) }
}

@Composable
private fun SavedImageSelections(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    val openToolSettings = LocalOpenToolSettings.current

    if (state.savedImages.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.savedImages.forEachIndexed { index, image ->
                key(image.mediaId) {
                    Column(Modifier.width(112.dp)) {
                        SavedImageCard(image, Modifier.width(80.dp), showActions = false)
                        TextButton(
                            enabled = !state.isSending,
                            onClick = { onAction(ChatsAction.RemoveSavedImage(image.mediaId)) },
                        ) { Text(stringResource(R.string.gaia_chats_remove_image_value, index + 1)) }
                    }
                }
            }
        }

        PaintedSelectionControls(state, onAction)
        val assistantTools =
            state.selectedAssistantId?.let { id ->
                state.assistants
                    .firstOrNull { it.id == id }
                    ?.tools
                    .orEmpty()
            }
        Text(
            ImageToolPolicy.guidance(
                state.imageCatalog,
                state.selectedModel,
                state.selectedToolFunctions,
                assistantTools,
                paintedSelection = state.savedImages.first().paintedDraft != null,
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        if (state.imageCatalog.discoveryFailed) {
            TextButton(onClick = {
                onAction(ChatsAction.RetryImageDiscovery)
            }) { Text(stringResource(R.string.gaia_chats_retry_image_discovery)) }
        }

        if (state.selectedAssistantId ==
            null
        ) {
            TextButton(onClick = openToolSettings) { Text(stringResource(R.string.gaia_chats_tool_settings)) }
        }
    }
}
