package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.InspectedAssignment
import com.gaiaframework.gaia.core.model.InspectedPeerMessage
import com.gaiaframework.gaia.core.model.InspectedReview
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun LazyListScope.teamDetails(
    view: TeamInspectionView,
    show: (String) -> Unit,
    expanded: Set<String>,
    toggle: (String) -> Unit,
) {
    inspectionSection("Agent team", expanded, toggle) {
        item { TeamOverview(view) }
        inspectionSection("Task dependencies", expanded, toggle, view.levels.size) {
            if (view.levels.isEmpty()) item { Hint("No retained tasks.") }
            itemsIndexed(view.levels) { index, (level, task) ->
                val key = "task:${task.key}"
                val rows = view.attempts.filter { it.task == task }
                val depth = level?.coerceAtMost(3) ?: 0
                Column(Modifier.fillMaxWidth().padding(start = (12 * depth).dp)) {
                    if (index == 0 || level != view.levels[index - 1].first) {
                        Hint(level?.let { "Level ${it + 1}" } ?: "Dependency order unavailable")
                    }
                    TaskBranch(task, rows, key in expanded, { toggle(key) }, show)
                }
            }
        }
        inspectionSection("Worker timeline", expanded, toggle, view.attempts.size) {
            item {
                Hint("From ${assignmentTimestamp(view.start) ?: "unknown start"} · local time. Overlapping bars include waits.")
                if (view.attempts.isEmpty()) Hint("No retained attempts.")
            }
            itemsIndexed(view.attempts) { index, row ->
                val key = "attempt:$index:${row.detail.childRunId}"
                TimelineAttempt(row, view.position(row), key in expanded, { toggle(key) }, show)
            }
        }
        teamAccounting(view, expanded, toggle)
        val notes = view.team.messages
        inspectionSection("Peer messages", expanded, toggle, notes.size) {
            item { PeerSummary(notes) }
            items(notes) { PeerHistory(it, view) }
        }
    }
}

@Composable
private fun PeerSummary(notes: List<InspectedPeerMessage>) {
    if (notes.isEmpty()) {
        Hint("No retained peer messages.")
    } else {
        val retrieved = notes.count { it.status == "retrieved" }
        Hint("$retrieved of ${notes.size} retrieved. Retrieval confirms inbox access only. Message contents are excluded.")
    }
}

@Composable
private fun TeamOverview(view: TeamInspectionView) {
    val team = view.team
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(team.summary.label(), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                NumberTile("Team elapsed", team.startedAt?.let { team.finishedAt.since(it) }.durationLabel())
                NumberTile("Peak overlap", team.peakConcurrentAttempts?.toString() ?: "—")
                NumberTile("Revisions", view.revisions.size.toString())
            }
            if (view.partial) Hint("Partial team history. Usage and timing may be incomplete.")
            if (view.active) Hint("Team in progress. Refresh to see the latest activity.")
            Hint("Peak overlap counts concurrent assignments, including waits. A dash means unavailable.")
        }
    }
}

@Composable
private fun TaskBranch(
    task: InspectedAssignment,
    rows: List<AssignmentAttempt>,
    open: Boolean,
    toggle: () -> Unit,
    show: (String) -> Unit,
) {
    val dependencies = if (task.dependsOn.isEmpty()) "No prerequisites" else "Depends on " + task.dependsOn.joinToString()
    ExpandableTeamRow(open, toggle) {
        Text("${task.key} · ${task.state.displayKey()}", style = MaterialTheme.typography.titleSmall)
        Hint("Current role · ${task.role} · ${rows.size.attemptCount()}")
        Hint(dependencies)
    }
    if (open) {
        if (task.dependsOn.isNotEmpty()) Metric("Dependency wait", task.dependencyWaitMs.durationLabel())
        if (task.reviews.isNotEmpty()) ReviewHistory(task.reviews)
        if (rows.isEmpty()) Hint("No retained attempts.") else AssignmentUsage("Task usage", rows)
        rows.forEach { AttemptDetails(it, show) }
    }
}

@Composable
private fun ReviewHistory(reviews: List<InspectedReview>) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Review history", style = MaterialTheme.typography.titleSmall)
        reviews.forEach { review ->
            val subject = review.attempt?.let { "Attempt $it" } ?: "Task"
            val decision = reviewDecision(review.decision)
            Text("$subject · $decision · ${review.actor.displayKey()}", style = MaterialTheme.typography.bodyMedium)
            TeamTimestamp("Decided", review.decidedAt)
        }
    }
}

@Composable
private fun TimelineAttempt(
    row: AssignmentAttempt,
    position: Pair<Float, Float>?,
    open: Boolean,
    toggle: () -> Unit,
    show: (String) -> Unit,
) {
    ExpandableTeamRow(open, toggle) {
        Metric(row.label, row.elapsed.durationLabel())
        position?.let { DurationBar(it, MaterialTheme.colorScheme.primary) }
        val offset = row.offset?.let { "+${it.durationLabel()}" } ?: "Start unavailable"
        Hint("$offset · ${row.workerLabel} · ${row.detail.status.displayKey()}")
        if (row.detail.revisionRequested) Hint("Requested revision")
        if (row.detail.pendingApproval) Hint("Awaiting approval")
    }
    if (open) AttemptDetails(row, show)
}

@Composable
private fun ExpandableTeamRow(
    open: Boolean,
    toggle: () -> Unit,
    heading: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = toggle)
            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { heading() }
        Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
    }
}

@Composable
private fun AttemptDetails(
    row: AssignmentAttempt,
    show: (String) -> Unit,
) {
    val attempt = row.detail
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val revision = if (attempt.revisionRequested) " · Requested revision" else ""
        Text("Attempt ${attempt.attempt} · ${attempt.status.displayKey()}$revision", style = MaterialTheme.typography.titleSmall)
        Hint(row.workerLabel)
        TeamTimestamp("Admitted", attempt.admittedAt)
        TeamTimestamp("Completed", attempt.completedAt)
        Metric("Duration", row.elapsed.durationLabel())
        Metric("Approval wait", attempt.approvalWaitMs.durationLabel())
        if (attempt.pendingApproval) Hint("Approval still pending. Open waits are excluded.")
        Metric("Review wait", attempt.reviewWaitMs.durationLabel())
        attempt.decision?.let {
            Metric("Decision", reviewDecision(it))
            TeamTimestamp("Decided", attempt.decidedAt)
        }
        if (row.child == null) {
            Hint("Child run and usage unavailable.")
        } else {
            TeamUsage(row.child.model ?: "Model unavailable", row.child.usage)
            TextButton(onClick = { show(row.child.runId) }) { Text("Inspect child run · ${row.label}") }
        }
    }
}

@Composable
private fun PeerHistory(
    note: InspectedPeerMessage,
    view: TeamInspectionView,
) {
    val status =
        when (note.status) {
            "retrieved" -> "Retrieved"
            "unretrieved" -> "Not retrieved before the attempt ended"
            "pending" -> "Pending retrieval"
            else -> "Retrieval unknown"
        }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${view.peer(note.senderRunId)} → ${view.peer(note.recipientRunId)}", style = MaterialTheme.typography.titleSmall)
        Hint(status)
        TeamTimestamp("Queued", note.queuedAt)
        if (note.status == "retrieved") {
            TeamTimestamp("Retrieved", note.retrievedAt)
            Metric("Retrieval latency", note.retrievedAt.since(note.queuedAt).durationLabel())
        }
    }
}

private fun reviewDecision(value: String): String =
    when (value) {
        "accept" -> "Accepted"
        "revise" -> "Revision requested"
        "block" -> "Blocked"
        "abandon" -> "Abandoned"
        else -> value.displayKey()
    }

@Composable
private fun TeamTimestamp(
    label: String,
    timestamp: String?,
) {
    val value =
        timestamp?.let {
            runCatching {
                Instant.parse(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm:ss.SSS"))
            }.getOrNull()
        }
    Hint("$label · ${value ?: "—"}")
}
