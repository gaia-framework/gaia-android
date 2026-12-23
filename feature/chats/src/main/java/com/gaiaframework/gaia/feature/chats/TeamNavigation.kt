package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.AgentTeamTask
import java.time.Instant

@Composable
internal fun TeamTabs(
    tabs: List<String>,
    active: String,
    select: (String) -> Unit,
) {
    PrimaryScrollableTabRow(selectedTabIndex = tabs.indexOf(active).coerceAtLeast(0), edgePadding = 0.dp) {
        tabs.forEach { title ->
            Tab(selected = active == title, onClick = { select(title) }, text = { Text(title) })
        }
    }
}

@Composable
internal fun PlanShortcuts(
    board: AgentTeam,
    editable: Boolean,
    actions: TeamLinks,
    submit: (TeamChange) -> Unit,
    navigateTab: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (editable) TeamFollowUp(board, submit)
        if (board.strategy != null) ReviewShortcut(board, actions, navigateTab)
        val count = board.notes.size
        if (count > 0) {
            TextButton(onClick = { navigateTab("Messages") }) { Text(if (count == 1) "1 peer message" else "$count peer messages") }
        }
    }
}

private val stateOrder = listOf("blocked", "review", "assigned", "ready", "waiting", "accepted", "abandoned", "cancelled")

internal fun AgentTeam.planGroups(): List<List<AgentTeamTask>> =
    tasks.groupBy { it.state }.values.sortedBy { group ->
        stateOrder.indexOf(group.first().state).takeIf { it >= 0 } ?: stateOrder.size
    }

internal fun String.planTitle(): String =
    when (this) {
        "review" -> "Needs review"
        "assigned" -> "In progress"
        "waiting" -> "Waiting for prerequisites"
        else -> label()
    }

internal fun AgentTeam.workerAssignments(worker: String) =
    tasks
        .flatMap { task ->
            task.attempts.filter { it.subagentId == worker }.map { "${task.key} · ${attemptRole(task, it)}" }
        }.distinct()

internal fun AgentTeam.pendingApprovals(links: TeamLinks) = tasks.flatMap { it.attempts }.filter(links::needsApproval)

@Composable
internal fun ApprovalCard(
    attempt: AgentTeamAttempt,
    board: AgentTeam,
    links: TeamLinks,
) {
    val task = board.tasks.firstOrNull { attempt in it.attempts }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (task != null) Text("${task.key} · ${board.attemptRole(task, attempt)}", style = MaterialTheme.typography.titleSmall)
            attempt.model?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            AttemptLink(attempt, links)
        }
    }
}

internal fun AgentTeamAttempt.elapsedLabel(): String? {
    val start = admittedAt ?: return null
    val end = completedAt ?: return null
    if (start <= 0 || end < start) return null
    val millis = end - start
    val seconds = millis / 1000
    return when {
        seconds == 0L -> "$millis ms"
        seconds < 60 -> "$seconds s"
        else -> "${seconds / 60} min ${seconds % 60} s"
    }
}

@Composable
internal fun AttemptTimes(attempt: AgentTeamAttempt) {
    val start = attempt.admittedAt?.takeIf { it > 0 } ?: return
    val label = assignmentTimestamp(Instant.ofEpochMilli(start).toString()) ?: return
    val duration = attempt.elapsedLabel()?.let { " · $it elapsed" }.orEmpty()
    Text("Admitted $label$duration", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
