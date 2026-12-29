package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.AgentTeamTask
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import kotlinx.coroutines.launch

@Composable
internal fun ColumnScope.AgentTeamInspector(
    state: SubagentsUiState,
    teams: AgentTeamController,
    model: SubagentsViewModel,
    history: @Composable ColumnScope.() -> Unit,
) {
    val root = state.parentRunId
    val selected = state.taskGroups.firstOrNull { it.parent.id == root }
    var tab by remember(root, selected?.teamMode) { mutableStateOf("Plan") }
    val view by teams.state.collectAsStateWithLifecycle()
    TeamParentSelector(state, view.saving, model)
    if (selected?.teamMode != true || root == null) {
        history()
        return
    }
    val tabs = view.tabsFor(root)
    TeamTabs(tabs, tab) { tab = it }
    val available = observeTeamPlan(selected, state.activeParent?.id, teams)
    val current = view.takeIf { it.root == root }
    when {
        tab == "Agents" -> {
            history()
        }
        !available && current?.board == null -> {
            Text("No plan for this run. The lead can answer directly.")
        }
        current == null -> {
            Text("Loading team plan…")
        }
        else -> {
            TeamBoardContent(
                current,
                tab,
                teams,
                TeamLinks(state.workers, model.teamEvidence, model.teamLibrary) {
                    model.selectWorker(it.subagentId)
                    model.selectRun(it.childRunId)
                    tab = "Agents"
                },
                navigateTab = { tab = if (it in tabs) it else "Activity" },
            )
        }
    }
}

@Composable
private fun observeTeamPlan(
    group: SubagentTaskGroup,
    active: String?,
    teams: AgentTeamController,
): Boolean {
    val root = group.parent.id
    val planned = group.team != null
    val canStart = active == root && group.error == null
    if (planned || canStart) {
        LifecycleStartEffect(root, planned) {
            teams.observe(root, planned)
            onStopOrDispose { teams.stop() }
        }
    }
    return planned || canStart
}

@Composable
internal fun TeamWorkerRoles(
    controller: AgentTeamController?,
    worker: String,
    root: String?,
) {
    if (controller == null) return
    val view by controller.state.collectAsStateWithLifecycle()
    val board = view.board?.takeIf { it.rootRunId == root } ?: return
    val work = board.workerAssignments(worker)
    if (work.isNotEmpty()) {
        Text(
            work.joinToString("\n"),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

private fun AgentTeamViewState.tabsFor(current: String) =
    if (board?.strategy != null && root == current) {
        listOf("Plan", "Reviews", "Agents", "Dependencies", "Workspace", "Messages", "Activity")
    } else {
        listOf("Plan", "Agents", "Activity")
    }

@Composable
private fun TeamBoardContent(
    view: AgentTeamViewState,
    tab: String,
    teams: AgentTeamController,
    actions: TeamLinks,
    navigateTab: (String) -> Unit,
) {
    val board = view.board
    TeamNotices(view, teams)
    if (board == null) {
        if (view.error == null) TeamWithoutBoard(view, tab, teams)
        return
    }
    androidx.compose.runtime.key(board.rootRunId, tab) {
        when (tab) {
            "Activity" -> TeamActivity(view, board, actions)
            "Workspace" -> TeamWorkspace(board, actions)
            "Messages" -> MessageThreads(board, actions)
            "Dependencies" -> DependencyMap(board, actions)
            "Reviews" -> TeamReviews(board, actions, view.editable, teams::submit)
            else -> TeamPlan(board, view.editable, actions, teams::submit, navigateTab)
        }
    }
}

@Composable
private fun TeamNotices(
    view: AgentTeamViewState,
    teams: AgentTeamController,
) {
    view.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = teams::refresh) { Text("Refresh plan") }
    }
    view.notice?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall) }
    if (view.retry) {
        Text("This plan has an unconfirmed change. Retry to check whether it was saved.")
        TextButton(onClick = teams::retry) { Text("Retry original change") }
    }
    if (view.saving && view.board != null) Text("Saving change…", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun TeamWithoutBoard(
    view: AgentTeamViewState,
    tab: String,
    teams: AgentTeamController,
) {
    when {
        view.saving -> Text("Saving plan…")
        view.creating == null -> Text("Loading team plan…")
        tab == "Activity" -> Text("No activity yet.")
        !view.retry -> TeamPlanStart(view.creating, teams::submit)
    }
}

@Composable
private fun TeamPlan(
    board: AgentTeam,
    editable: Boolean,
    actions: TeamLinks,
    submit: (TeamChange) -> Unit,
    navigateTab: (String) -> Unit,
) {
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val groups = remember(board.tasks) { board.planGroups() }
    val positions = remember(groups) { groups.dependencyPositions() }
    val navigate: (String) -> Unit = { key ->
        positions[key]?.let { index -> scope.launch { scroll.animateScrollToItem(index) } }
    }
    LazyColumn(Modifier.testTag("AgentTeamPlan"), state = scroll, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            PlanHeader(board, navigate)
            if (board.strategy != null) ExecutionStrategy(board, editable, submit)
            PlanShortcuts(board, editable, actions, submit, navigateTab)
        }
        groups.forEach { group ->
            item { SectionTitle("${group.first().state.planTitle()} (${group.size})") }
            items(group, key = { it.key }) { task ->
                TeamTask(board, task, actions, navigate) {
                    val role = board.roles.firstOrNull { it.key == task.role }
                    if (editable && role != null) TeamActions(board, task, role, actions, submit)
                }
            }
        }
    }
}

@Composable
private fun PlanHeader(
    board: AgentTeam,
    navigate: (String) -> Unit,
) {
    val accepted = board.tasks.count { it.state == "accepted" }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(board.objective, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text("${board.status.label()} · $accepted of ${board.tasks.size} accepted", color = MaterialTheme.colorScheme.primary)
        LinearProgressIndicator(
            progress = { accepted.toFloat() / board.tasks.size.coerceAtLeast(1) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (board.tasks.size > 2) {
            GaiaChoicePicker(
                "Jump to task",
                "",
                board.tasks.map {
                    GaiaChoice(it.key, "${it.key} · ${board.roleName(it)}", "${it.state.label()} · ${it.instructions.take(120)}")
                },
                onSelect = navigate,
            )
        }
    }
}

@Composable
private fun TeamTask(
    board: AgentTeam,
    task: AgentTeamTask,
    actions: TeamLinks,
    navigate: (String) -> Unit,
    controls: @Composable () -> Unit,
) {
    OutlinedCard(Modifier.fillMaxWidth().testTag("TeamTask:${task.key}")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${task.key} · ${board.roleName(task)}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            TaskStatus(task, board.limits?.messaging == true)
            Text(task.instructions)
            TeamDetail("Acceptance criteria", task.acceptance)
            TaskRequirements(task)
            if (task.dependsOn.isNotEmpty()) {
                Text("Depends on", style = MaterialTheme.typography.labelLarge)
                task.dependsOn.forEach { id ->
                    val source = board.tasks.firstOrNull { it.key == id }
                    TextButton(enabled = source != null, onClick = { navigate(id) }) {
                        Text(source?.let { "$id · ${board.roleName(it)} · ${it.state.label()}" } ?: "$id · Unavailable")
                    }
                }
            }
            task.reason?.takeIf { it != task.attempts.lastOrNull()?.reason }?.let { TeamDetail("Reason", it.teamReason()) }
            TeamAttempts(task, actions)
            controls()
        }
    }
}

@Composable
private fun TaskStatus(
    task: AgentTeamTask,
    messaging: Boolean,
) {
    val label =
        when (task.state) {
            "review" -> "Needs review"
            "waiting" -> "Waiting for prerequisites"
            else -> task.state.label()
        }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(label, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge)
        }
        if (messaging && task.allowMessages) {
            Text("Peer messages enabled", Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun TeamDetail(
    title: String,
    value: String,
) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium)
}

internal fun String.label() = replace('_', ' ').replace('.', ' ').replaceFirstChar { it.titlecase() }

@Composable
private fun TeamParentSelector(
    state: SubagentsUiState,
    saving: Boolean,
    model: SubagentsViewModel,
) {
    if (state.taskGroups.size > 1) {
        GaiaChoicePicker(
            "Parent run",
            state.parentRunId.orEmpty(),
            state.taskGroups.map {
                val title = it.team?.objective ?: assignmentTimestamp(it.parent.createdAt) ?: it.parent.id
                GaiaChoice(it.parent.id, title)
            },
            enabled = !saving && !state.busy,
            onSelect = model::selectParent,
        )
    }
}

@Composable
private fun AttemptContext(
    attempt: AgentTeamAttempt,
    task: AgentTeamTask,
) {
    AttemptModel(attempt)
    attempt.requirements?.let { original ->
        if (original.resources != task.resources) {
            TeamDetail("Original exclusive resources", original.resources.joinToString().ifEmpty { "None" })
        }
        if (original.readResources != task.readResources) {
            TeamDetail("Original shared reads", original.readResources.joinToString().ifEmpty { "None" })
        }
    }
    attempt.role?.takeIf { it != task.role }?.let { TeamDetail("Original role", it) }
    attempt.instructions?.takeIf { it != task.instructions }?.let { TeamDetail("Original instructions", it) }
    attempt.acceptance?.takeIf { it != task.acceptance }?.let { TeamDetail("Original criteria", it) }
    attempt.requirements
        ?.expectedResult
        ?.takeIf { it != task.expectedResult }
        ?.let { TeamDetail("Original expected result", it) }
}

@Composable
internal fun TeamAttempts(
    task: AgentTeamTask,
    links: TeamLinks,
) {
    task.attempts.forEach { attempt ->
        HorizontalDivider()
        Text("Attempt ${attempt.attempt} · ${attempt.status.label()}", style = MaterialTheme.typography.labelLarge)
        attempt.inputs.forEach { TeamDetail("Source", "${it.taskKey} · ${it.findingKey} · revision ${it.revision}") }
        AttemptTimes(attempt)
        AttemptContext(attempt, task)
        attempt.result?.let { TeamDetail(if (attempt.resultTruncated) "Result preview" else "Result", it) }
        if (attempt.resultTruncated) Text("Open the attempt for the full result.", style = MaterialTheme.typography.bodySmall)
        attempt.decision?.let { TeamDetail("Decision", it.label()) }
        attempt.reason?.let { TeamDetail("Reason", it.teamReason()) }
        AttemptLink(attempt, links)
    }
    SharedFindings(task)
}

@Composable
private fun SharedFindings(task: AgentTeamTask) {
    task.findings.forEach {
        TeamDetail("Shared finding · ${it.key}", it.text)
        EvidenceFiles(it.mediaIds)
        if (it.artifactVersions.isNotEmpty()) {
            TeamDetail("Artifacts", it.artifactVersions.joinToString { artifact -> "${artifact.key} v${artifact.version}" })
        } else if (it.artifactKeys.isNotEmpty()) {
            TeamDetail("Artifacts", it.artifactKeys.joinToString())
        }
    }
}
