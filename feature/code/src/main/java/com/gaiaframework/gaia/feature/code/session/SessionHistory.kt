package com.gaiaframework.gaia.feature.code.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTurn
import com.gaiaframework.code.RunEntry
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.feature.code.Metadata

internal fun LazyListScope.sessionHistory(
    session: CodeSession,
    expanded: Boolean,
    toggle: () -> Unit,
) {
    if (session.history.isEmpty() && session.checkpoints.isEmpty()) return
    item { HistoryToggle("Task history", expanded, toggle) }
    if (!expanded) return
    itemsIndexed(session.history, key = { index, _ -> "history-${session.id}-$index" }) { _, turn ->
        GaiaCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HistoryEntry(turn)
            }
        }
    }
    if (session.checkpoints.isNotEmpty()) {
        item { Metadata("Checkpoints") }
        items(session.checkpoints.size) { index ->
            SelectionContainer { Text(session.checkpoints[index], style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable private fun HistoryToggle(
    title: String,
    expanded: Boolean,
    toggle: () -> Unit,
) {
    TextButton(
        onClick = toggle,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f))
            Icon(
                if (expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
                null,
                Modifier.size(22.dp),
            )
        }
    }
}

/** Only public summaries and progress entries belong in the compact Assistant view. */
private fun RunEntry.isHistoryEntry() = (kind == "reasoning" || kind == "progress") && text.isNotBlank()

@Composable private fun HistoryReasoning(turn: CodeTurn) {
    val run = turn.activity ?: return
    val entries = remember(run.entries) { run.entries.filter { it.isHistoryEntry() } }
    val count = remember(entries) { entries.count { it.kind == "reasoning" } }
    if (count == 0) return
    var expanded by rememberSaveable(run.id) { mutableStateOf(false) }
    val title = if (expanded) "Hide reasoning" else "Show reasoning"
    HistoryToggle(if (count == 1) title else "$title ($count)", expanded) { expanded = !expanded }
    if (expanded) {
        entries.forEach { entry ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Metadata(if (entry.kind == "reasoning") "Reasoning" else "Progress")
                SelectionContainer { Text(entry.text, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable private fun HistoryEntry(turn: CodeTurn) {
    Metadata("You")
    SelectionContainer { Text(turn.prompt, style = MaterialTheme.typography.bodyLarge) }
    HistoryReasoning(turn)
    if (turn.summary.isNotBlank()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Metadata(turn.model?.let { "GAIA · $it" } ?: "GAIA")
        SelectionContainer { Text(turn.summary) }
    } else {
        turn.model?.let { Metadata(it) }
    }
}
