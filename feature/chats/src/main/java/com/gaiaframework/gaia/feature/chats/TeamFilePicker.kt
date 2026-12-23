package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.ui.ExpandedEditorDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal fun MediaPage.evidence() =
    items
        .filter { it.id.isNotBlank() && it.status == "ready" }
        .map {
            TeamEvidence(it.id, it.name.ifBlank { it.type.label() })
        }.distinctBy { it.id }

internal fun evidenceCount(size: Int) = if (size == 1) "1 evidence file" else "$size evidence files"

@Composable
internal fun TeamLinks.TeamFilePicker(
    number: Int,
    latest: AgentTeamAttempt,
    initial: List<TeamEvidence>,
    dismiss: () -> Unit,
    confirm: (List<TeamEvidence>) -> Unit,
) {
    var selection by remember { mutableStateOf(initial) }
    var library by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val title = "Evidence · Finding $number"
    ExpandedEditorDialog(title, dismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = dismiss) { Text("Cancel") }
        }
        HorizontalDivider()
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!library, { library = false }, label = { Text("Attempt ${latest.attempt}") })
            if (this@TeamFilePicker.library != null) FilterChip(library, { library = true }, label = { Text("Media Library") })
        }
        if (library) {
            OutlinedTextField(
                query,
                { query = it.take(200) },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                label = { Text("Search ready files") },
                singleLine = true,
            )
        }
        FileChoices(
            selection,
            this@TeamFilePicker.library.takeIf { library },
            query.trim().takeIf { library && it.isNotEmpty() },
            { loadEvidence(latest) },
        ) { selection = it }
        HorizontalDivider()
        Button(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            onClick = { confirm(selection) },
        ) { Text("Use selected files (${selection.size}/4)") }
    }
}

private data class EvidencePage(
    val files: List<TeamEvidence> = emptyList(),
    val next: String? = null,
    val loading: Boolean = true,
    val error: Boolean = false,
)

@Composable
private fun ColumnScope.FileChoices(
    selected: List<TeamEvidence>,
    library: TeamLibrary?,
    query: String?,
    result: suspend () -> List<TeamEvidence>,
    change: (List<TeamEvidence>) -> Unit,
) {
    var page by remember(library, query) { mutableStateOf(EvidencePage()) }
    var cursor by remember(library, query) { mutableStateOf<String?>(null) }
    var retry by remember { mutableStateOf(false) }
    LaunchedEffect(library, query, cursor, retry) {
        page = page.copy(loading = true, error = false)
        page = page.loadNext(query, cursor, library, result)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
        item { Text("Selected · ${selected.size} of 4", style = MaterialTheme.typography.titleSmall) }
        items(selected, key = { "selected/${it.id}" }) { file ->
            TeamCheck(file.title, true) { change(selected - file) }
        }
        item { HorizontalDivider() }
        val ids = selected.map { it.id }
        items(page.files.filterNot { it.id in ids }, key = { "choice/${it.id}" }) { file ->
            TeamCheck(file.title, false, selected.size < 4) { change(selected + file) }
        }
        item {
            when {
                page.loading -> Text("Loading files…")
                page.error -> TextButton(onClick = { retry = !retry }) { Text("Couldn’t load files. Retry") }
                page.next != null -> TextButton(onClick = { cursor = page.next }) { Text("Load more files") }
                page.files.isEmpty() -> Text(if (library == null) "No files in this result." else "No matching ready files.")
            }
        }
    }
}

private suspend fun EvidencePage.loadNext(
    query: String?,
    cursor: String?,
    library: TeamLibrary?,
    result: suspend () -> List<TeamEvidence>,
): EvidencePage {
    if (query != null && cursor == null) delay(350)
    return try {
        if (library == null) {
            EvidencePage(result(), loading = false)
        } else {
            val next = library.page(query, cursor)
            val choices = (files + next.evidence()).distinctBy { it.id }
            EvidencePage(choices, next.nextCursor?.takeUnless { it == cursor || it.isBlank() }, loading = false)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        copy(loading = false, error = true)
    }
}
