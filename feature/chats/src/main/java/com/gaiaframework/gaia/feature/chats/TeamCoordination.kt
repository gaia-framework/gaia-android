package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.AgentTeamResultSchema
import com.gaiaframework.gaia.core.model.AgentTeamTask
import com.gaiaframework.gaia.core.ui.TeamStrategyPicker
import kotlinx.coroutines.launch

@Composable
internal fun ExecutionStrategy(
    board: AgentTeam,
    editable: Boolean,
    submit: (TeamChange) -> Unit,
) {
    var selected by remember(board.revision) { mutableStateOf<String?>(null) }
    TeamStrategyPicker(board.strategy, editable) { if (it != board.strategy) selected = it }
    selected?.let { strategy ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Switch to ${strategy.label()}?") },
            text = {
                Text("This changes who can start and review tasks. Ready tasks may start immediately and use the run budget.")
            },
            confirmButton = {
                Button(enabled = editable, onClick = {
                    selected = null
                    submit(TeamChange.Strategy(board.revision, strategy))
                }) { Text("Change strategy") }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Cancel") } },
        )
    }
}

internal fun String.teamReason() = if (this == "team_resource_lost") "Resource lock expired. Review this attempt before retrying." else this

@Composable
internal fun AttemptModel(attempt: AgentTeamAttempt) {
    attempt.model?.let { TeamDetail("Model used", it) }
    attempt.fallbackReason?.let { TeamDetail("Reason for fallback", it.label()) }
}

@Composable
internal fun TaskRequirements(task: AgentTeamTask) {
    ResultRequirements(task)
    if (task.requiredFindings.isNotEmpty()) TeamDetail("Required findings", task.requiredFindings.joinToString())
    if (task.requiredArtifacts.isNotEmpty()) TeamDetail("Required artifacts", task.requiredArtifacts.joinToString())
    if (task.resources.isNotEmpty()) TeamDetail("Exclusive resources", task.resources.joinToString())
    if (task.readResources.isNotEmpty()) TeamDetail("Shared read access", task.readResources.joinToString())
    if (task.independentReview) Text("Independent reviewer required", style = MaterialTheme.typography.labelLarge)
    task.maxAttempts?.let { Text("${task.attempts.size} of $it attempts used", style = MaterialTheme.typography.labelLarge) }
}

@Composable
internal fun ResultRequirements(task: AgentTeamTask) {
    task.expectedResult?.let { TeamDetail("Expected result", it) }
    task.maxRequests?.let { TeamDetail("Model request limit", it.toString()) }
    task.resultSchema?.let { TeamDetail("Result fields", it.summary()) }
}

internal fun AgentTeamResultSchema.summary() =
    properties.entries.joinToString("\n") { (name, field) ->
        val required = if (name in required) "required" else "optional"
        "$name · ${field.type} · $required"
    }

internal fun AgentTeam.levels(): List<List<AgentTeamTask>> {
    val result = mutableListOf<List<AgentTeamTask>>()
    val remaining = tasks.toMutableList()
    val visited = mutableSetOf<String>()
    while (remaining.isNotEmpty()) {
        val group = remaining.filter { visited.containsAll(it.dependsOn) }
        if (group.isEmpty()) {
            result.add(remaining)
            break
        }
        result.add(group)
        group.forEach { visited.add(it.key) }
        remaining.removeAll { it.key in visited }
    }
    return result
}

@Composable
internal fun DependencyMap(
    board: AgentTeam,
    links: TeamLinks,
) {
    val levels = remember(board.tasks) { board.levels() }
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val positions = remember(levels) { levels.dependencyPositions() }
    var selected by remember { mutableStateOf<String?>(null) }
    LazyColumn(state = scroll, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Tasks are grouped by prerequisites. Select one to inspect its inputs and dependents.") }
        levels.forEachIndexed { index, tasks ->
            item { SectionTitle(if (index == 0) "Starting tasks" else "↓ Stage ${index + 1}") }
            items(tasks, key = { it.key }) { task ->
                val expanded = task.key == selected
                OutlinedCard(onClick = { selected = if (expanded) null else task.key }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (task.dependsOn.isNotEmpty()) {
                            Text(task.dependsOn.joinToString(" + ") + " → " + task.key, color = MaterialTheme.colorScheme.primary)
                        }
                        Text("${task.key} · ${board.roleName(task)} · ${task.state.label()}", style = MaterialTheme.typography.titleSmall)
                        if (expanded) {
                            DependencyDetails(board, task, links) { key ->
                                positions[key]?.let { position ->
                                    selected = key
                                    scope.launch { scroll.animateScrollToItem(position) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun List<List<AgentTeamTask>>.dependencyPositions(): Map<String, Int> =
    buildMap {
        var index = 1
        for (stage in this@dependencyPositions) {
            index++ // Stage heading.
            for (task in stage) put(task.key, index++)
        }
    }

@Composable
private fun DependencyDetails(
    board: AgentTeam,
    task: AgentTeamTask,
    links: TeamLinks,
    select: (String) -> Unit,
) {
    Text(task.instructions)
    TeamDetail("Acceptance criteria", task.acceptance)
    TaskRequirements(task)
    task.reason?.let { TeamDetail("Reason", it.teamReason()) }
    val worker = task.attempts.lastOrNull()?.subagentId
    links.workers
        .firstOrNull { it.id == worker }
        ?.name
        ?.let { TeamDetail("Worker", it) }
    DependencyLinks("Depends on", board.tasks.filter { it.key in task.dependsOn }, select)
    DependencyLinks("Unlocks", board.tasks.filter { task.key in it.dependsOn }, select)
    TeamAttempts(task, links)
}

@Composable
private fun DependencyLinks(
    title: String,
    tasks: List<AgentTeamTask>,
    select: (String) -> Unit,
) {
    if (tasks.isEmpty()) return
    Text(title, style = MaterialTheme.typography.labelLarge)
    tasks.forEach { task ->
        TextButton(onClick = { select(task.key) }) { Text("View ${task.key} · ${task.state.label()}") }
    }
}

@Composable
internal fun SectionTitle(value: String) {
    Text(value, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun ReviewShortcut(
    board: AgentTeam,
    links: TeamLinks,
    navigateTab: (String) -> Unit,
) {
    val count = board.tasks.count { it.state in setOf("blocked", "review") } + board.pendingApprovals(links).size
    if (count > 0) {
        TextButton(onClick = { navigateTab("Reviews") }) { Text("Needs attention ($count)") }
    }
}

@Composable
private fun ReviewPreview(
    attempt: AgentTeamAttempt,
    links: TeamLinks,
) {
    AttemptModel(attempt)
    attempt.result?.let {
        TeamDetail(if (attempt.resultTruncated) "Result preview" else "Result", it)
    }
    AttemptLink(attempt, links)
}

@Composable
internal fun TeamReviews(
    board: AgentTeam,
    links: TeamLinks,
    editable: Boolean,
    submit: (TeamChange) -> Unit,
) {
    val pending = board.tasks.filter { it.state == "review" || it.state == "blocked" }
    val approvals = board.pendingApprovals(links)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (approvals.isNotEmpty()) {
            item { SectionTitle("Tool approvals") }
            items(approvals, key = { it.childRunId }) { ApprovalCard(it, board, links) }
        }
        item { SectionTitle("Results and blockers") }
        if (pending.isEmpty()) item { Text("No results waiting for review.") }
        items(pending, key = { it.key }) { task ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${task.key} · ${board.roleName(task)}", style = MaterialTheme.typography.titleSmall)
                    task.reason?.let { TeamDetail(task.state.label(), it.teamReason()) }
                    TeamDetail("Acceptance criteria", task.acceptance)
                    TaskRequirements(task)
                    task.attempts.lastOrNull()?.let { ReviewPreview(it, links) }
                    val role = board.roles.firstOrNull { it.key == task.role }
                    if (editable && role != null) TeamActions(board, task, role, links, submit)
                }
            }
        }
    }
}
