package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.AgentTeamEvent
import com.gaiaframework.gaia.core.model.AgentTeamNote
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.model.Subagent

internal fun interface TeamLibrary {
    suspend fun page(
        query: String?,
        cursor: String?,
    ): MediaPage
}

internal data class TeamLinks(
    val workers: List<Subagent>,
    val loadEvidence: suspend (AgentTeamAttempt) -> List<TeamEvidence>,
    val library: TeamLibrary?,
    val inspect: (AgentTeamAttempt) -> Unit,
) {
    fun needsApproval(attempt: AgentTeamAttempt) =
        workers.any { it.id == attempt.subagentId && it.currentRunId == attempt.childRunId && it.needsApprovalReview }
}

internal fun AgentTeam.attemptFor(event: AgentTeamEvent): AgentTeamAttempt? {
    val id = event.childRunId ?: return null
    return tasks.firstOrNull { it.key == event.taskKey }?.attempts?.singleOrNull {
        it.childRunId == id && (event.attempt == null || it.attempt == event.attempt)
    }
}

@Composable
internal fun AttemptLink(
    attempt: AgentTeamAttempt,
    links: TeamLinks,
) {
    val available = links.workers.any { it.id == attempt.subagentId }
    val label = "Attempt ${attempt.attempt} · ${attempt.status.label()}"
    when {
        !available -> Text("$label · Worker unavailable", style = MaterialTheme.typography.bodySmall)
        links.needsApproval(attempt) ->
            FilledTonalButton(onClick = { links.inspect(attempt) }) {
                Text("Review tool approval · Attempt ${attempt.attempt}")
            }
        else ->
            TextButton(onClick = { links.inspect(attempt) }) {
                Text("Open attempt ${attempt.attempt} · ${attempt.status.label()}")
            }
    }
}

@Composable
internal fun TeamActivity(
    view: AgentTeamViewState,
    board: AgentTeam,
    links: TeamLinks,
) {
    val approvals = board.tasks.flatMap { it.attempts }.filter(links::needsApproval)
    LazyColumn(Modifier.testTag("AgentTeamActivity"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (approvals.isNotEmpty()) {
            item { ActivityHeading("Tool approvals") }
            items(approvals, key = { it.childRunId }) { AttemptLink(it, links) }
        }
        if (board.notes.isNotEmpty()) {
            item { ActivityHeading("Peer messages") }
            items(board.notes, key = { it.id }) { note -> PeerMessage(note, board, links) }
        }
        item { ActivityHeading("Plan history") }
        if (view.events.isEmpty()) item { Text("No activity yet.") }
        items(view.events, key = { it.sequence }) { event ->
            val title = listOfNotNull(event.taskKey, event.kind.label(), event.actor.label()).joinToString(" · ")
            TeamDetail(title, assignmentTimestamp(event.createdAt) ?: event.createdAt)
            event.reason?.let { Text(it) }
            board.attemptFor(event)?.let { AttemptLink(it, links) }
            HorizontalDivider()
        }
    }
}

@Composable
private fun ActivityHeading(title: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun PeerMessage(
    note: AgentTeamNote,
    board: AgentTeam,
    links: TeamLinks,
) {
    val from = board.tasks.firstOrNull { it.key == note.from }
    val to = board.tasks.firstOrNull { it.key == note.to }
    val recipient = to?.attempts?.singleOrNull { it.childRunId == note.recipientRunId }
    val status = note.deliveryLabel(board, recipient)
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${note.from} → ${note.to} · $status", style = MaterialTheme.typography.labelLarge)
            if (from != null && to != null) {
                Text("${board.roleName(from)} → ${board.roleName(to)}", style = MaterialTheme.typography.titleSmall)
            }
            Text(note.text)
            Text("Sent · ${assignmentTimestamp(note.createdAt) ?: note.createdAt}", style = MaterialTheme.typography.bodySmall)
            note.deliveredAt?.let {
                Text("Retrieved · ${assignmentTimestamp(it) ?: it}", style = MaterialTheme.typography.bodySmall)
            }
            if (recipient != null) AttemptLink(recipient, links)
        }
    }
}

internal fun AgentTeamNote.deliveryLabel(
    board: AgentTeam,
    recipient: AgentTeamAttempt?,
) = when {
    deliveredAt != null -> "Retrieved"
    !isTeamInProgress(board.status) -> "Not retrieved"
    recipient == null -> "Retrieval unknown"
    recipient.status in setOf("completed", "failed", "cancelled") -> "Not retrieved"
    else -> "Pending retrieval"
}
