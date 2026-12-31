package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentProgressReport
import com.gaiaframework.gaia.core.ui.ApprovalPreview
import com.gaiaframework.gaia.core.ui.canReviewSensitiveCalls
import com.gaiaframework.gaia.core.ui.voice.LocalSubagentAuthorizationScope

private const val ALL_ACTIVITY_TAB = "All activity"

@Composable
@Suppress("LongParameterList") // Message-bound launchers choose lightweight observation without duplicating inspectors.
internal fun SubagentsLauncher(
    conversationId: String,
    parentRunId: String?,
    onOpenLink: (String) -> Unit,
    viewModel: SubagentsViewModel? = null,
    displayState: ChatsUiState = ChatsUiState(),
    observeWhenClosed: Boolean = true,
) {
    val shared = LocalConversationSubagents.current
    if (shared != null && viewModel == null) {
        ConversationRunSubagents(shared, parentRunId)
        return
    }
    val model = viewModel ?: return
    val state by model.state.collectAsStateWithLifecycle()
    val open by model.inspectorOpen.collectAsStateWithLifecycle()
    LifecycleStartEffect(conversationId, parentRunId, open to observeWhenClosed) {
        if (open || observeWhenClosed) model.observe(conversationId, parentRunId, inspect = open)
        onStopOrDispose { model.stopObserving() }
    }
    TextButton(onClick = {
        model.observe(conversationId, parentRunId)
        model.setInspectorOpen(true, conversationOverview = true, focusedParentRunId = parentRunId)
    }) { Text(subagentRunLabel(state.workers)) }
    if (open) {
        SubagentsContent(state, onOpenLink, {
            model.setInspectorOpen(false)
        }, model, displayState)
    }
}

@Suppress("LongParameterList") // Standalone inspector entry also supports injected fixtures and display preferences.
@Composable
fun SubagentsDialog(
    conversationId: String,
    parentRunId: String?,
    onOpenLink: (String) -> Unit,
    onDismiss: () -> Unit,
    viewModel: SubagentsViewModel =
        hiltViewModel(key = "subagents:${LocalSubagentAuthorizationScope.current}:$conversationId:$parentRunId"),
    displayState: ChatsUiState = ChatsUiState(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(conversationId, parentRunId) {
        viewModel.observe(conversationId, parentRunId)
        onStopOrDispose { viewModel.stopObserving() }
    }
    SubagentsContent(state, onOpenLink, onDismiss, viewModel, displayState)
}

@Composable
internal fun SubagentsContent(
    state: SubagentsUiState,
    onOpenLink: (String) -> Unit,
    onDismiss: () -> Unit,
    viewModel: SubagentsViewModel,
    displayState: ChatsUiState,
) {
    val initialFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(state.selectedId) {
            withFrameNanos { }
            initialFocus.requestFocus()
            keyboard?.hide()
        }
        Surface(Modifier.fillMaxSize().focusRequester(initialFocus).focusable(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(state.inspectorTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
                val teams = viewModel.board
                if (teams != null && state.taskGroups.any { it.teamMode }) {
                    AgentTeamInspector(state, teams, viewModel) {
                        SubagentInspectorHistory(state, viewModel, displayState, onOpenLink)
                    }
                } else {
                    SubagentInspectorHistory(state, viewModel, displayState, onOpenLink)
                }
            }
        }
    }
}

private class SubagentHistoryNavigation {
    var tab by mutableStateOf(ALL_ACTIVITY_TAB)
    var assignmentId by mutableStateOf<String?>(null)
    var highlighted by mutableStateOf(true)
    var restoredInstructionId by mutableStateOf<String?>(null)
    var revision by mutableStateOf(0)
    var focusedKey: Pair<Int, String>? = null

    fun instruction(state: SubagentsUiState): String? {
        val run =
            state.runs.firstOrNull { it.id == assignmentId }
                ?: state.runs.firstOrNull { it.parentRunId == state.focusedParentRunId }
        return if (assignmentId == null) {
            restoredInstructionId ?: run?.let { assignmentInstruction(it, state.messages)?.id }
        } else {
            run?.let { assignmentInstruction(it, state.messages)?.id }
        }
    }

    fun all(
        state: SubagentsUiState,
        model: SubagentsViewModel,
    ) {
        restoredInstructionId = instruction(state)
        assignmentId = null
        highlighted = false
        revision++
        model.selectRun(null)
        tab = ALL_ACTIVITY_TAB
    }

    fun select(
        id: String,
        model: SubagentsViewModel,
    ) {
        assignmentId = id
        highlighted = true
        revision++
        model.selectRun(id)
        tab = ALL_ACTIVITY_TAB
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SubagentInspectorHistory(
    state: SubagentsUiState,
    model: SubagentsViewModel,
    display: ChatsUiState,
    onOpenLink: (String) -> Unit,
) {
    val navigation =
        remember(state.selectedId) {
            SubagentHistoryNavigation().apply {
                assignmentId = state.teamHistoryAssignment
            }
        }
    val requestId = navigation.instruction(state)
    val listState = rememberFocusedSubagentList(state)
    LaunchedEffect(state.loading, requestId, navigation.revision, navigation.tab) {
        if (!state.loading && navigation.tab == ALL_ACTIVITY_TAB && requestId != null) {
            val key = navigation.revision to requestId
            val index = subagentChatMessages(state, navigation.assignmentId).indexOfFirst { it.id == requestId }
            if (navigation.focusedKey != key && index >= 0) {
                navigation.focusedKey = key
                listState.scrollToItem(3 + state.visibleWorkerEntries().size + index)
                kotlinx.coroutines.delay(2000)
                navigation.highlighted = false
            }
        }
    }
    LazyColumn(
        Modifier.weight(1f).widthIn(max = 840.dp).testTag("SubagentInspectorList"),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("retained-explanation") {
            Text(
                if (state.isTeam) {
                    "Select an agent to review assignments, tool approvals and messages."
                } else {
                    "Retained in this conversation for future assignments."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        workerItems(state, model)
        selectedWorkerHistory(state, navigation, model, display, onOpenLink)
        subagentHistoryComposer(state, navigation, model)
    }
}

private fun LazyListScope.selectedWorkerHistory(
    state: SubagentsUiState,
    navigation: SubagentHistoryNavigation,
    model: SubagentsViewModel,
    display: ChatsUiState,
    onOpenLink: (String) -> Unit,
) {
    if (state.selectedId == null) return
    item("inspection") {
        ChildRunInspection(state, model, navigation.tab) {
            if (it == ALL_ACTIVITY_TAB) navigation.all(state, model) else navigation.tab = it
        }
        if (navigation.assignmentId != null && navigation.tab == ALL_ACTIVITY_TAB) {
            TextButton(onClick = { navigation.all(state, model) }) { Text("← Back to all activity") }
        }
    }
    if (navigation.tab == ALL_ACTIVITY_TAB) {
        childTranscript(
            state,
            onOpenLink,
            display,
            navigation.assignmentId,
            navigation.instruction(state).takeIf { navigation.highlighted },
        )
    }
    if (navigation.tab == "Assignments") subagentAssignmentHistory(state, display) { navigation.select(it, model) }
    if (state.showInstructionComposer) {
        item("new-worker") {
            TextButton(onClick = { model.selectWorker(null) }, enabled = !state.busy) { Text("New subagent") }
        }
    }
}

private fun LazyListScope.subagentHistoryComposer(
    state: SubagentsUiState,
    navigation: SubagentHistoryNavigation,
    model: SubagentsViewModel,
) {
    if (state.showInstructionComposer && navigation.tab == ALL_ACTIVITY_TAB && navigation.assignmentId == null) {
        item("composer") { ChildTaskComposer(state, model) }
    }
    state.unconfirmedInstruction?.let { pending ->
        item("unconfirmed") { SubagentUnconfirmedInstruction(pending, state.busy, model::retryUnconfirmedInstruction) }
    }
    state.error?.let { error -> item("error") { Text(error, color = MaterialTheme.colorScheme.error) } }
}

private fun LazyListScope.workerItems(
    state: SubagentsUiState,
    viewModel: SubagentsViewModel,
) {
    if (state.loading) item("loading") { CircularProgressIndicator() }
    if (!state.loading && state.noConversationWorkers) {
        item("empty") { Text("No subagents in this conversation yet.") }
    }
    if (state.selectedId != null) {
        item("back-to-workers") {
            TextButton(onClick = { viewModel.selectWorker(null) }, enabled = !state.busy) { Text("Back to subagents") }
        }
    }
    itemsIndexed(state.visibleWorkerEntries(), key = { _, entry -> "worker:${entry.worker.id}" }) { index, entry ->
        WorkerSummary(entry.worker, index, state, viewModel, entry.parentRunId)
    }
}

@Composable
private fun WorkerSummary(
    worker: Subagent,
    index: Int,
    state: SubagentsUiState,
    viewModel: SubagentsViewModel,
    parentId: String,
) {
    Surface(
        onClick = {
            if (state.selectedId != worker.id) {
                viewModel.selectParent(parentId)
                viewModel.selectWorker(worker.id)
            }
        },
        enabled = !state.busy,
        shape = MaterialTheme.shapes.medium,
        color =
            if (state.selectedId == worker.id && state.parentRunId == parentId) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        modifier =
            Modifier.fillMaxWidth().testTag(
                "SubagentOverviewWorker:${worker.id}",
            ),
    ) {
        Column(Modifier.padding(12.dp).testTag("SubagentWorker:${worker.id}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SubagentSummaryContent(worker, "Subagent ${index + 1}")
            if (state.isTeam) TeamWorkerRoles(viewModel.board, worker.id, state.parentRunId)
        }
    }
}

internal fun workerStatus(worker: Subagent): String =
    when {
        worker.state == "closed" -> "Closed"
        worker.state == "closing" -> "Closing"
        worker.currentRunId == null -> retainedWorkerStatus(worker)
        else -> activeWorkerStatus(worker)
    }

private fun retainedWorkerStatus(worker: Subagent): String =
    when {
        worker.latestRunStatus in TERMINAL_WORKER_STATUSES -> WORKER_STATUS_LABELS[worker.latestRunStatus] ?: "Ready"
        worker.latestRunId == null -> "Ready"
        worker.latestRunStatus == "queued" -> "Queued"
        worker.latestRunStatus == "running" && worker.latestRunStatusDetail == "queued_subagent" -> "Queued"
        else -> "Ready"
    }

private fun activeWorkerStatus(worker: Subagent): String =
    when {
        worker.needsApprovalReview -> "Needs approval"
        worker.currentRunStatus == "running" -> ACTIVE_WORKER_DETAIL_LABELS[worker.currentRunStatusDetail] ?: "Working"
        else -> WORKER_STATUS_LABELS[worker.currentRunStatus] ?: "Working"
    }

internal val subagentReportOrder = compareBy<SubagentProgressReport>({ it.createdAt }, { it.childRunId }, { it.sequence }, { it.id })

private val ACTIVE_WORKER_DETAIL_LABELS =
    mapOf(
        "queued_subagent" to "Queued",
        "waiting_for_subagents" to "Waiting",
        "waiting_for_budget" to "Paused at execution limit",
        "waiting_for_recovery" to "Paused for recovery",
    )
private val TERMINAL_WORKER_STATUSES = setOf("completed", "failed", "cancelled")

private val WORKER_STATUS_LABELS =
    mapOf(
        "waiting_for_approval" to "Needs approval",
        "queued" to "Queued",
        "running" to "Working",
        "waiting_for_subagents" to "Waiting",
        "completed" to "Completed",
        "failed" to "Needs attention",
        "cancelled" to "Stopped",
    )

@Composable
private fun ChildRunInspection(
    state: SubagentsUiState,
    model: SubagentsViewModel,
    tab: String,
    selectTab: (String) -> Unit,
) {
    HorizontalDivider()
    val worker = state.workers.firstOrNull { it.id == state.selectedId }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(ALL_ACTIVITY_TAB, "Assignments", "Details").forEach { label ->
            FilterChip(selected = tab == label, onClick = { selectTab(label) }, label = { Text(label) })
        }
    }
    if (tab == "Details") ChildConfiguration(worker, fullSubagentAssignment(worker?.task, state.messages, worker?.assignment))
    ChildRunActions(state, model)
}

@Composable
private fun ChildRunActions(
    state: SubagentsUiState,
    model: SubagentsViewModel,
) {
    if (state.selectedWorker?.state == "closed" || state.selectedWorker?.state == "closing") {
        Text(
            "This subagent is ${state.selectedWorker?.state}. Its assignment, context and run history remain available.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    state.currentApproval?.let { approval ->
        Text("Child Run approval", style = MaterialTheme.typography.titleSmall)
        Text(approval.summary)
        ApprovalPreview(approval)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { model.decideApproval(true) },
                enabled = !state.busy && approval.canReviewSensitiveCalls(),
            ) { Text("Approve child") }
            TextButton(onClick = { model.decideApproval(false) }, enabled = !state.busy) { Text("Reject child") }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.selectedWorker?.currentRunId != null && !state.reviewingHistoricalAssignment) {
            TextButton(onClick = model::stopRun, enabled = state.canActOnCurrentWorker) {
                Text("Stop current work")
            }
        }
        TextButton(onClick = model::closeWorker, enabled = state.canActOnCurrentWorker) { Text("Close subagent") }
    }
}

@Composable
private fun ChildConfiguration(
    worker: Subagent?,
    fullAssignment: String?,
) {
    var showAssignment by remember(worker?.id) { mutableStateOf(false) }
    var showInstructions by remember(worker?.id) { mutableStateOf(false) }
    worker?.model?.let { Text("Model - $it", style = MaterialTheme.typography.labelLarge) }
    Text("Shared context - ${worker?.sharedContext ?: "Not provided"}")
    fullAssignment?.let { assignment ->
        TextButton(onClick = { showAssignment = !showAssignment }) { Text(if (showAssignment) "Hide assignment" else "Show assignment") }
        if (showAssignment) SelectionContainer { Text(assignment, Modifier.testTag("SubagentFullAssignment")) }
    }
    worker?.instructions?.let { instructions ->
        TextButton(onClick = { showInstructions = !showInstructions }) {
            Text(if (showInstructions) "Hide frozen instructions" else "Show frozen instructions")
        }
        if (showInstructions) Text(instructions)
    }
}

@Composable
private fun ChildTaskComposer(
    state: SubagentsUiState,
    model: SubagentsViewModel,
) {
    val worker = state.workers.firstOrNull { it.id == state.selectedId }
    if (worker != null && worker.state != "open") {
        if (state.draft.isNotBlank()) {
            Text("Unsent instruction", style = MaterialTheme.typography.labelMedium)
            SelectionContainer { Text(state.draft) }
        }
        return
    }
    val enabled = state.canSubmitInstruction
    if (worker == null) SubagentNameField(state, model, enabled)
    OutlinedTextField(
        value = state.draft,
        onValueChange = { model.draftChanged(it) },
        enabled = enabled,
        label = { Text(if (worker == null) "Task to delegate" else "Follow-up for this worker") },
        modifier = Modifier.fillMaxWidth(),
        maxLines = 5,
    )
    Button(onClick = model::submit, enabled = state.canSendInstruction) {
        Text(
            if (state.busy) {
                "Sending..."
            } else if (worker == null) {
                "Delegate"
            } else {
                "Send follow-up"
            },
        )
    }
    if (state.activeDelegatedParentId == null) {
        Text("Retained for the next task. Start a delegated parent task to send another instruction.")
    }
}

@Composable
private fun SubagentNameField(
    state: SubagentsUiState,
    model: SubagentsViewModel,
    enabled: Boolean,
) {
    OutlinedTextField(
        value = state.nameDraft,
        onValueChange = { model.draftChanged(name = it) },
        enabled = enabled,
        label = { Text("Subagent name") },
        supportingText = { Text("A stable name for this worker, up to 80 characters.") },
        isError = state.nameDraft.isNotEmpty() && !validSubagentName(state.nameDraft),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun rememberFocusedSubagentList(state: SubagentsUiState): androidx.compose.foundation.lazy.LazyListState {
    val listState = rememberLazyListState()
    LaunchedEffect(state.focusedParentRunId, state.loading, state.selectedId) {
        if (!state.loading && state.selectedId == null && state.focusedParentRunId != null) {
            val index = state.visibleWorkerEntries().indexOfFirst { it.parentRunId == state.focusedParentRunId }
            if (index >= 0) listState.scrollToItem(index + 1)
        }
    }
    return listState
}
