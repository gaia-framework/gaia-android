package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

@Composable
internal fun ConfirmWorkflowAction(
    label: String,
    detail: String,
    busy: Boolean,
    accept: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, enabled = !busy) { Text(label) }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label + "?") },
            text = { Text(detail) },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    accept()
                }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Go back") } },
        )
    }
}
