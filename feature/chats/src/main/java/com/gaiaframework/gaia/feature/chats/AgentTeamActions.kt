package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamInput
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTask

@Composable
internal fun TeamActions(
    board: AgentTeam,
    task: AgentTeamTask,
    role: AgentTeamRole,
    links: TeamLinks,
    submit: (TeamChange) -> Unit,
) {
    if (task.state !in setOf("ready", "blocked", "waiting", "review")) return
    var selected by remember(task.revision) { mutableStateOf<String?>(null) }
    val choices = task.actions(board)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        choices.forEach { action ->
            when (action) {
                "accept", "assign" -> FilledTonalButton(onClick = { selected = action }) { Text(action.actionLabel()) }
                "abandon" -> TextButton(onClick = { selected = action }) { Text("Abandon", color = MaterialTheme.colorScheme.error) }
                else -> TextButton(onClick = { selected = action }) { Text(action.actionLabel()) }
            }
        }
    }
    selected?.let { action ->
        if (action == "edit") {
            TeamTaskEditor(board, task, { selected = null }) {
                selected = null
                submit(it)
            }
        } else if (action == "assign") {
            TeamAssignment(board, task, role, { selected = null }) {
                selected = null
                submit(it)
            }
        } else {
            links.TeamReview(board, task, action, { selected = null }) {
                selected = null
                submit(it)
            }
        }
    }
}

private fun AgentTeamTask.hasAttemptsLeft(board: AgentTeam) =
    attempts.size < minOf(maxAttempts ?: Int.MAX_VALUE, board.limits?.maxAttempts ?: Int.MAX_VALUE)

private fun AgentTeamTask.actions(board: AgentTeam) =
    buildList {
        val remaining = hasAttemptsLeft(board)
        if (state == "ready" && remaining) add("assign")
        if (state == "review" && attempts.lastOrNull()?.status == "completed") add("accept")
        if (canRequestRevision && remaining) add("revise")
        if (state == "review") add("block") else add("edit")
        add("abandon")
    }

private val AgentTeamTask.canRequestRevision: Boolean get() = state in setOf("blocked", "review") && attempts.isNotEmpty()

internal fun String.actionLabel() =
    when (this) {
        "revise" -> "Request changes"
        "edit" -> "Edit task"
        else -> label()
    }

@Composable
private fun TeamAssignment(
    board: AgentTeam,
    task: AgentTeamTask,
    role: AgentTeamRole,
    dismiss: () -> Unit,
    submit: (TeamChange) -> Unit,
) {
    var inputs by remember(board.revision) { mutableStateOf(emptyList<AgentTeamInput>()) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Assign ${task.key} to ${role.name}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(task.instructions)
                val sources = board.tasks.filter { it.key in task.dependsOn && it.state == "accepted" && it.findings.isNotEmpty() }
                if (sources.isNotEmpty()) {
                    Text("Share selected findings and their evidence · ${inputs.size} of 8 selected")
                }
                sources.forEach { source ->
                    source.findings.forEach { finding ->
                        val ref = AgentTeamInput(source.key, source.revision, finding.key)
                        val files = if (finding.mediaIds.isEmpty()) "" else " · ${evidenceCount(finding.mediaIds.size)}"
                        val artifacts =
                            finding.artifactKeys
                                .takeIf { it.isNotEmpty() }
                                ?.joinToString(prefix = " · ")
                                .orEmpty()
                        TeamCheck(
                            "${source.key} · Revision ${source.revision}$files$artifacts\n${finding.text}",
                            ref in inputs,
                            ref in inputs || inputs.size < 8,
                        ) { inputs = if (it) inputs + ref else inputs - ref }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { submit(TeamChange.Assign(task, role, inputs)) }) { Text("Assign") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
