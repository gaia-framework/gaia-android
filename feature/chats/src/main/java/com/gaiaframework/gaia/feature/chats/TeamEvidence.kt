package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.AgentTeamFinding
import com.gaiaframework.gaia.core.model.AgentTeamTask
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.ui.ExpandedEditorDialog

internal data class TeamEvidence(
    val id: String,
    val title: String,
)

internal fun List<ConversationMessage>.evidenceFor(run: Run): List<TeamEvidence> {
    val result =
        singleOrNull {
            it.id == run.resultMessageId &&
                it.conversationId == run.conversationId &&
                it.role == "assistant" &&
                (it.runId == null || it.runId == run.id)
        } ?: return emptyList()
    return result.content
        .mapIndexedNotNull { index, item ->
            item.mediaId?.takeIf(String::isNotBlank)?.let { TeamEvidence(it, item.fileName ?: "${item.type.label()} ${index + 1}") }
        }.distinctBy { it.id }
}

@Composable
internal fun TeamReview(
    task: AgentTeamTask,
    action: String,
    links: TeamLinks,
    dismiss: () -> Unit,
    submit: (TeamChange) -> Unit,
) {
    var reason by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf(task.instructions) }
    var findings by remember { mutableStateOf(listOf(AgentTeamFinding("review", ""))) }
    val title = "${action.actionLabel()} · ${task.key}"
    val latest = task.attempts.lastOrNull()
    ExpandedEditorDialog(title, dismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = dismiss) { Text("Cancel") }
        }
        HorizontalDivider()
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TeamDetail("Acceptance criteria", task.acceptance)
            latest?.result?.let { TeamDetail("Result · Attempt ${latest.attempt}", it) }
            TeamField(reason, "Reason") { reason = it.take(2_000) }
            if (action == "revise") {
                TeamField(instructions, "Revised instructions") { instructions = it.take(12_000) }
                Text("The task returns to the plan for a new attempt.", style = MaterialTheme.typography.bodySmall)
            }
            if (action == "abandon") {
                Text("This ends the task and blocks work that depends on it.", color = MaterialTheme.colorScheme.error)
            }
            if (action == "accept" && latest != null) {
                Text(
                    "Accepting unlocks dependent work. Tool calls still need their own approval.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Findings(latest, links, findings) { findings = it }
            }
        }
        HorizontalDivider()
        Button(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            onClick = {
                val selected = findings.filter { it.text.isNotBlank() }.map { it.copy(text = it.text.trim()) }
                val revision = instructions.trim().takeIf { action == "revise" && it != task.instructions }
                submit(TeamChange.Review(task, action, reason.trim(), selected, revision))
            },
            enabled = validDecision(reason, action, instructions, findings),
        ) { Text(if (action == "accept") "Confirm acceptance" else action.actionLabel()) }
    }
}

private fun validDecision(
    reason: String,
    action: String,
    instructions: String,
    findings: List<AgentTeamFinding>,
) = reason.isNotBlank() &&
    (action != "revise" || instructions.isNotBlank()) &&
    findings.none { it.text.isBlank() && it.mediaIds.isNotEmpty() }

@Composable
private fun Findings(
    latest: AgentTeamAttempt,
    links: TeamLinks,
    findings: List<AgentTeamFinding>,
    change: (List<AgentTeamFinding>) -> Unit,
) {
    var editor by remember { mutableStateOf<Int?>(null) }
    var files by remember { mutableStateOf(emptyMap<String, TeamEvidence>()) }
    Text("Share up to four findings with dependent tasks.", style = MaterialTheme.typography.bodySmall)
    findings.forEachIndexed { index, finding ->
        fun replace(next: AgentTeamFinding) = change(findings.toMutableList().also { it[index] = next })
        TeamField(finding.text, "Finding ${index + 1} (optional)") { replace(finding.copy(text = it.take(2_000))) }
        val selected = finding.mediaIds.mapNotNull { files[it] }
        selected.forEach { file ->
            TeamCheck(file.title, true) {
                replace(finding.copy(mediaIds = finding.mediaIds - file.id))
            }
        }
        if (selected.isNotEmpty() && finding.text.isBlank()) Text("Describe the finding for these files.")
        TextButton(onClick = { editor = index }) { Text("Choose evidence for finding ${index + 1}") }
        if (editor == index) {
            links.TeamFilePicker(index + 1, latest, selected, { editor = null }) { choices ->
                files = files + choices.associateBy { it.id }
                replace(finding.copy(mediaIds = choices.map { it.id }))
                editor = null
            }
        }
    }
    if (findings.size < 4) {
        TextButton(onClick = { change(findings + AgentTeamFinding("review${findings.size + 1}", "")) }) { Text("Add finding") }
    }
}
