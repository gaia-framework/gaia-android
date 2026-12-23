package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamArtifact
import com.gaiaframework.gaia.core.model.AgentTeamKnowledge
import com.gaiaframework.gaia.core.model.AgentTeamNote
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.LocalOpenSavedMedia

@Composable
internal fun TeamWorkspace(
    board: AgentTeam,
    links: TeamLinks,
) {
    var displayKnowledge by remember(board.rootRunId) { mutableStateOf(false) }
    val groups = remember(board.artifacts) { board.artifacts.groupBy { it.key } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionTitle("Team workspace")
            if (board.knowledge.isNotEmpty()) {
                TextButton(onClick = { displayKnowledge = !displayKnowledge }) {
                    Text(if (displayKnowledge) "Hide project knowledge" else "Project knowledge (${board.knowledge.size})")
                }
            }
        }
        if (displayKnowledge) {
            items(board.knowledge) { ProjectKnowledge(it) }
        }
        item {
            SectionTitle("Current run")
            if (groups.isEmpty()) Text("Artifacts published by workers will appear here.")
        }
        items(groups.keys.toList(), key = { it }) { key ->
            ArtifactVersions(groups.getValue(key).sortedByDescending { it.version }, board, links)
        }
    }
}

@Composable
private fun ArtifactVersions(
    versions: List<AgentTeamArtifact>,
    board: AgentTeam,
    links: TeamLinks,
) {
    var chosen by remember { mutableStateOf<Int?>(null) }
    var compare by remember { mutableStateOf(false) }
    val current = versions.find { it.version == chosen } ?: versions.first()
    val previous = versions.firstOrNull { it.version < current.version }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(current.title, style = MaterialTheme.typography.titleSmall)
            Text("${current.key} · ${current.taskKey}", color = MaterialTheme.colorScheme.primary)
            if (versions.size > 1) {
                GaiaChoicePicker(
                    "Version",
                    current.version.toString(),
                    versions.map { GaiaChoice(it.version.toString(), "Version ${it.version}", it.title) },
                ) {
                    chosen = it.toIntOrNull()
                    compare = false
                }
            }
            ArtifactContent(current, board, links)
            if (previous != null) {
                TextButton(onClick = { compare = !compare }) {
                    Text(if (compare) "Hide previous version" else "Compare with version ${previous.version}")
                }
                if (compare) ArtifactContent(previous, board, links)
            }
        }
    }
}

@Composable
private fun ProjectKnowledge(finding: AgentTeamKnowledge) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Accepted finding · ${finding.key}", style = MaterialTheme.typography.titleSmall)
            Text("Task ${finding.taskKey} · Run ${finding.rootRunId}", style = MaterialTheme.typography.labelMedium)
            SelectionContainer { Text(finding.text) }
            finding.artifacts.forEach { snapshot ->
                Text(snapshot.title, style = MaterialTheme.typography.titleSmall)
                Text("${snapshot.key} · Version ${snapshot.version}", color = MaterialTheme.colorScheme.primary)
                SelectionContainer { Text(snapshot.text) }
            }
        }
    }
}

@Composable
private fun ArtifactContent(
    item: AgentTeamArtifact,
    board: AgentTeam,
    links: TeamLinks,
) {
    val task = board.tasks.firstOrNull { it.key == item.taskKey }
    val author = task?.attempts?.firstOrNull { it.childRunId == item.childRunId }
    Text("Version ${item.version} · ${assignmentTimestamp(item.createdAt) ?: item.createdAt}", style = MaterialTheme.typography.labelLarge)
    SelectionContainer { Text(item.text) }
    EvidenceFiles(item.mediaIds)
    if (author != null) {
        Text(
            "${item.taskKey} · ${board.attemptRole(task, author)} · Attempt ${author.attempt}",
            style = MaterialTheme.typography.labelLarge,
        )
        AttemptLink(author, links)
    }
}

@Composable
internal fun EvidenceFiles(ids: List<String>) {
    if (ids.isEmpty()) return
    Text(evidenceCount(ids.size))
    val open = LocalOpenSavedMedia.current ?: return
    ids.forEachIndexed { index, id ->
        TextButton(onClick = { open(id) }) { Text("Open evidence file ${index + 1}") }
    }
}

internal fun List<AgentTeamNote>.threads(): Map<String, List<AgentTeamNote>> {
    val messages = associateBy { it.id }
    return groupBy { note ->
        var cursor = note
        val visited = mutableSetOf<String>()
        while (visited.add(cursor.id)) {
            val parent = messages[cursor.replyTo] ?: break
            cursor = parent
        }
        cursor.id
    }.mapValues { (root, thread) ->
        thread.sortedWith(compareBy<AgentTeamNote> { it.id != root }.thenBy { it.createdAt })
    }
}

// Keep both sides of a conversation visible when filtering by a reply's type.
internal fun Map<String, List<AgentTeamNote>>.byKind(kind: String?) =
    entries
        .filter { entry -> kind == null || entry.value.any { it.kind == kind } }
        .sortedByDescending { entry -> entry.value.maxOf { it.createdAt } }

@Composable
internal fun MessageThreads(
    board: AgentTeam,
    links: TeamLinks,
) {
    val threads = remember(board.notes) { board.notes.threads() }
    var kind by remember(board.rootRunId) { mutableStateOf<String?>(null) }
    val visible = remember(threads, kind) { threads.byKind(kind) }
    val types = remember(board.notes) { board.notes.distinctBy { it.kind } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            SectionTitle("Peer messages")
            if (threads.isEmpty()) Text("No messages between workers yet.")
            if (types.size > 1) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(kind == null, { kind = null }, label = { Text("All threads") })
                    types.forEach { type ->
                        val count = board.notes.count { it.kind == type.kind }
                        FilterChip(kind == type.kind, { kind = type.kind }, label = { Text("${type.kindLabel()} ($count)") })
                    }
                }
            }
        }
        visible.forEach { (id, notes) ->
            if (notes.size > 1) item { Text("Thread · ${notes.size} messages", style = MaterialTheme.typography.labelLarge) }
            items(notes, key = { it.id }) { note ->
                Column(Modifier.padding(start = if (note.id == id) 0.dp else 16.dp)) {
                    PeerMessage(note, board, links)
                }
            }
        }
    }
}
