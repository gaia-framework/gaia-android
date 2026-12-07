package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.WorkflowRecord

@Composable
internal fun WorkflowArchiveAction(
    record: WorkflowRecord,
    busy: Boolean,
    archive: (WorkflowRecord) -> Unit,
) {
    var confirming by remember(record.id, record.revision) { mutableStateOf(false) }
    TextButton(onClick = { confirming = true }, enabled = !busy) { Text("Archive workflow") }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Archive " + record.name + "?") },
            text = {
                Text(
                    "Archiving is permanent. Unsaved edits will be discarded. Execution history and published templates remain available.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    archive(record)
                }, enabled = !busy) { Text("Archive") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Keep active") } },
        )
    }
}

@Composable
internal fun WorkflowArchivedDetails(record: WorkflowRecord) {
    Text(record.name, style = MaterialTheme.typography.titleLarge)
    Text("Archived workflow", style = MaterialTheme.typography.labelLarge)
    var expanded by remember(record.id) { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide graph" else "View graph") }
    if (expanded) SelectionContainer { Text(WorkflowGraphEditor.show(record.draft)) }
}
