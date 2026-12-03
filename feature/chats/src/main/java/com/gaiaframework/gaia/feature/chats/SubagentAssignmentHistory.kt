package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus

internal fun LazyListScope.subagentAssignmentHistory(
    state: SubagentsUiState,
    displayState: ChatsUiState,
    onSelect: (String) -> Unit,
) {
    item("assignment-history-heading") {
        Text("Assignments", style = MaterialTheme.typography.titleMedium)
        Text("Newest first. Open a task to see its messages and tools.", style = MaterialTheme.typography.bodySmall)
    }
    val ordered = state.runs.distinctBy(Run::id).sortedByDescending { it.createdAt.orEmpty() }
    items(ordered, key = { "assignment:${it.id}" }) { run ->
        Card(
            onClick = { onSelect(run.id) },
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().testTag("SubagentAssignment:${run.id}"),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        assignmentInstruction(run, state.messages)?.plainText()?.takeIf(String::isNotBlank)
                            ?: assignmentParentTitle(run, state.parents, displayState.messages),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AssignmentStatusPill(run)
                }
                Text(
                    assignmentCardOutcome(run, state.messages),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
                assignmentCreated(run)?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                assignmentDuration(run)?.let { Text("Run duration $it", style = MaterialTheme.typography.labelSmall) }
                Text("View activity →", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AssignmentStatusPill(run: Run) {
    val dark = isSystemInDarkTheme()
    val palette = if (dark) DARK_ASSIGNMENT_COLORS else LIGHT_ASSIGNMENT_COLORS
    val colors = palette.getValue(assignmentTone(run))
    Surface(color = colors.first, contentColor = colors.second, shape = RoundedCornerShape(50)) {
        Text(assignmentStatus(run), Modifier.padding(horizontal = 9.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
    }
}

internal fun assignmentTone(run: Run): String =
    when (run.status) {
        RunStatus.COMPLETED -> "success"
        RunStatus.FAILED -> "danger"
        RunStatus.CANCELLED, RunStatus.UNKNOWN -> "neutral"
        else -> detailTone(run)
    }

private fun detailTone(run: Run): String =
    when (run.statusDetail) {
        "waiting_for_approval", "waiting_for_voice_context", "waiting_for_recovery", "waiting_for_budget", "cancelling" -> "warning"
        "waiting_for_workspace", "waiting_for_subagents" -> "info"
        null, "" ->
            when (run.status) {
                RunStatus.RUNNING, RunStatus.WAITING_FOR_SUBAGENTS -> "info"
                RunStatus.WAITING_FOR_APPROVAL -> "warning"
                else -> "neutral"
            }
        else -> "neutral"
    }

private val LIGHT_ASSIGNMENT_COLORS =
    mapOf(
        "success" to (Color(0xFFE4F4EA) to Color(0xFF17643A)),
        "danger" to (Color(0xFFFDE8E8) to Color(0xFFA22525)),
        "warning" to (Color(0xFFFFF1CC) to Color(0xFF795400)),
        "info" to (Color(0xFFE6EFFF) to Color(0xFF2458A6)),
        "neutral" to (Color(0xFFEEF0F2) to Color(0xFF4B5563)),
    )
private val DARK_ASSIGNMENT_COLORS =
    mapOf(
        "success" to (Color(0xFF203C2D) to Color(0xFF9ADBB2)),
        "danger" to (Color(0xFF47292C) to Color(0xFFFFB6BC)),
        "warning" to (Color(0xFF44381D) to Color(0xFFF6D58A)),
        "info" to (Color(0xFF24364E) to Color(0xFFAECFFF)),
        "neutral" to (Color(0xFF35383E) to Color(0xFFD8DCE3)),
    )
private val ASSIGNMENT_DETAILS =
    mapOf(
        "cancelling" to "Cancelling",
        "waiting_for_approval" to "Waiting for approval",
        "waiting_for_voice_context" to "Waiting for your response",
        "waiting_for_recovery" to "Paused for recovery",
        "waiting_for_budget" to "Paused at execution limit",
        "queued_subagent" to "Queued",
        "queued_backpressure" to "Queued",
        "waiting_for_workspace" to "Preparing workspace",
        "waiting_for_subagents" to "Waiting for subagents",
    )
private val ASSIGNMENT_LABELS =
    mapOf(
        RunStatus.COMPLETED to "Completed",
        RunStatus.FAILED to "Failed",
        RunStatus.CANCELLED to "Cancelled",
        RunStatus.QUEUED to "Queued",
        RunStatus.UNKNOWN to "Unknown",
        RunStatus.RUNNING to "Running",
        RunStatus.WAITING_FOR_APPROVAL to "Waiting for approval",
        RunStatus.WAITING_FOR_SUBAGENTS to "Waiting for subagents",
    )

internal fun assignmentStatus(run: Run): String =
    if (run.status in setOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED, RunStatus.UNKNOWN)) {
        ASSIGNMENT_LABELS.getValue(run.status)
    } else if (!run.statusDetail.isNullOrBlank()) {
        ASSIGNMENT_DETAILS[run.statusDetail] ?: "Unknown"
    } else {
        ASSIGNMENT_LABELS.getValue(run.status)
    }
