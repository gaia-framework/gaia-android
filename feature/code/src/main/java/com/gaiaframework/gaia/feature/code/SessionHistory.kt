package com.gaiaframework.gaia.feature.code

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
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
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTurn
import com.gaiaframework.gaia.core.designsystem.GaiaCard

internal fun LazyListScope.sessionHistory(session: CodeSession) {
    if (session.history.isEmpty() && session.checkpoints.isEmpty()) return
    item {
        var expanded by remember(session.id) { mutableStateOf(false) }
        TextButton(onClick = { expanded = !expanded }) {
            Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                if (expanded) "Collapse" else "Expand",
            )
            Text("Task history")
        }
        if (expanded) {
            GaiaCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    session.history.forEachIndexed { index, turn -> HistoryEntry(index, turn) }
                    if (session.checkpoints.isNotEmpty()) {
                        Metadata("Checkpoints")
                        session.checkpoints.forEach { revision ->
                            SelectionContainer { Text(revision, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun HistoryEntry(
    index: Int,
    turn: CodeTurn,
) {
    Metadata("Turn ${index + 1}")
    turn.model?.let { Metadata(it) }
    Text(turn.prompt, style = MaterialTheme.typography.labelLarge)
    if (turn.summary.isNotBlank()) Text(turn.summary)
}
