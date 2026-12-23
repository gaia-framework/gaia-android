package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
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
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamArtifact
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
internal fun TeamLinks.TeamReview(
    board: AgentTeam,
    task: AgentTeamTask,
    action: String,
    dismiss: () -> Unit,
    submit: (TeamChange) -> Unit,
) {
    var reason by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf(task.instructions) }
    var findings by remember {
        mutableStateOf(task.requiredFindings.ifEmpty { listOf("review") }.map { AgentTeamFinding(it, "") })
    }
    val title = "${action.actionLabel()} · ${task.key}"
    val latest = task.attempts.lastOrNull()
    val artifacts =
        board.artifacts
            .filter { it.taskKey == task.key && it.childRunId == latest?.childRunId }
            .groupBy { it.key }
            .values
            .map { items -> items.maxBy { it.version } }
    val missing = task.requiredArtifacts - findings.flatMap { it.artifactKeys }.toSet()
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
            ReviewContext(task, latest, this@TeamReview, dismiss)
            TeamField(reason, "Reason") { reason = it.take(2_000) }
            if (action == "revise") {
                TeamField(instructions, "Revised instructions") { instructions = it.take(12_000) }
                Text("The task returns to the plan for a new attempt.", style = MaterialTheme.typography.bodySmall)
            }
            if (action == "abandon") {
                Text("This ends the task and blocks work that depends on it.", color = MaterialTheme.colorScheme.error)
            }
            if (action == "accept" && latest != null) {
                ReviewNotice(missing, artifacts)
                val evidence = FindingOptions(latest, task.requiredFindings, artifacts)
                Findings(evidence, this@TeamReview, findings) { findings = it }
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
            enabled =
                task.validDecision(reason, action, instructions, findings),
        ) { Text(if (action == "accept") "Confirm acceptance" else action.actionLabel()) }
    }
}

@Composable
private fun ReviewContext(
    task: AgentTeamTask,
    latest: AgentTeamAttempt?,
    links: TeamLinks,
    dismiss: () -> Unit,
) {
    TeamDetail("Acceptance criteria", task.acceptance)
    ResultRequirements(task)
    latest?.let { AttemptModel(it) }
    latest?.result?.let { TeamDetail("Result · Attempt ${latest.attempt}", it) }
    if (latest?.resultTruncated == true) {
        Text("Result preview truncated. Open the attempt to review the full result before accepting.")
        val available = links.workers.any { it.id == latest.subagentId }
        TextButton(enabled = available, onClick = {
            dismiss()
            links.inspect(latest)
        }) { Text(if (available) "Open full result" else "Worker unavailable") }
    }
}

@Composable
private fun ReviewNotice(
    missing: List<String>,
    artifacts: List<AgentTeamArtifact>,
) {
    Text(
        "Accepting unlocks dependent work. Tool calls still need their own approval.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (missing.isNotEmpty()) {
        Text("Required artifacts · ${missing.joinToString()}")
        if (missing.any { key -> artifacts.none { it.key == key } }) {
            Text("Missing from this attempt. Request changes or block the task.", color = MaterialTheme.colorScheme.error)
        }
    }
}

internal fun AgentTeamTask.hasEvidence(findings: List<AgentTeamFinding>): Boolean {
    val supplied = findings.filter { it.text.isNotBlank() }
    return supplied.map { it.key }.containsAll(requiredFindings) &&
        supplied.flatMap { it.artifactKeys }.containsAll(requiredArtifacts)
}

private fun AgentTeamTask.validDecision(
    reason: String,
    action: String,
    instructions: String,
    findings: List<AgentTeamFinding>,
) = reason.isNotBlank() &&
    (action != "accept" || hasEvidence(findings)) &&
    (action != "revise" || instructions.isNotBlank()) &&
    findings.none { it.needsDescription() }

private fun AgentTeamFinding.needsDescription() = text.isBlank() && (mediaIds.isNotEmpty() || artifactKeys.isNotEmpty())

@Composable
private fun SelectArtifacts(
    artifacts: List<AgentTeamArtifact>,
    finding: AgentTeamFinding,
    replace: (AgentTeamFinding) -> Unit,
) {
    artifacts.forEach { artifact ->
        val selected = artifact.key in finding.artifactKeys
        var preview by remember(artifact.key, artifact.version) { mutableStateOf(false) }
        TeamCheck("${artifact.title} · ${artifact.key} v${artifact.version}", selected, selected || finding.artifactKeys.size < 4) {
            replace(finding.copy(artifactKeys = if (it) finding.artifactKeys + artifact.key else finding.artifactKeys - artifact.key))
        }
        TextButton(onClick = { preview = !preview }) {
            Text(if (preview) "Hide ${artifact.key}" else "Preview ${artifact.key} v${artifact.version}")
        }
        if (preview) {
            SelectionContainer { Text(artifact.text) }
            EvidenceFiles(artifact.mediaIds)
        }
    }
}

private data class FindingOptions(
    val latest: AgentTeamAttempt,
    val required: List<String>,
    val artifacts: List<AgentTeamArtifact>,
)

@Composable
private fun Findings(
    evidence: FindingOptions,
    links: TeamLinks,
    findings: List<AgentTeamFinding>,
    change: (List<AgentTeamFinding>) -> Unit,
) {
    var editor by remember { mutableStateOf<Int?>(null) }
    var files by remember { mutableStateOf(emptyMap<String, TeamEvidence>()) }
    Text("Share up to four findings with dependent tasks.", style = MaterialTheme.typography.bodySmall)
    findings.forEachIndexed { index, finding ->
        fun replace(next: AgentTeamFinding) = change(findings.toMutableList().also { it[index] = next })
        val label = if (finding.key in evidence.required) "Required · ${finding.key}" else "Finding ${index + 1} (optional)"
        TeamField(finding.text, label) { replace(finding.copy(text = it.take(2_000))) }
        SelectArtifacts(evidence.artifacts, finding, ::replace)
        val selected = finding.mediaIds.mapNotNull { files[it] }
        selected.forEach { file ->
            TeamCheck(file.title, true) {
                replace(finding.copy(mediaIds = finding.mediaIds - file.id))
            }
        }
        if (finding.needsDescription()) {
            Text("Describe this evidence before confirming.", color = MaterialTheme.colorScheme.error)
        }
        TextButton(onClick = { editor = index }) { Text("Choose evidence for finding ${index + 1}") }
        if (editor == index) {
            links.TeamFilePicker(index + 1, evidence.latest, selected, { editor = null }) { choices ->
                files = files + choices.associateBy { it.id }
                replace(finding.copy(mediaIds = choices.map { it.id }))
                editor = null
            }
        }
    }
    if (findings.size < 4) {
        TextButton(onClick = {
            val key = generateSequence(2) { it + 1 }.map { "review$it" }.first { name -> findings.none { it.key == name } }
            change(findings + AgentTeamFinding(key, ""))
        }) { Text("Add finding") }
    }
}
