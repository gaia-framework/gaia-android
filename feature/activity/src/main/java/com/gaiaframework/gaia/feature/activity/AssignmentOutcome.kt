package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.gaiaframework.gaia.core.ui.GaiaSensitiveCopyButton

@Composable
internal fun AssignmentOutcome(result: String) {
    if (result.length <= 180 && '\n' !in result) {
        ActivityCard {
            SectionTitle("Outcome")
            SelectionContainer { Text(result) }
        }
        return
    }
    var opened by remember(result) { mutableStateOf(false) }
    OutlinedButton({ opened = true }) { Text("View private report") }
    if (!opened) return
    val lines = remember(result) { result.lines() }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { opened = false },
        title = { Text("Private report") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(lines) { line ->
                    SelectionContainer { Text(line, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        },
        confirmButton = { TextButton({ opened = false }) { Text("Close") } },
        dismissButton = { GaiaSensitiveCopyButton(result, "Copy report", "Private report") },
    )
}
