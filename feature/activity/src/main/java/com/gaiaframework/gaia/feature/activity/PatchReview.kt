package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.gaiaframework.gaia.core.ui.GaiaSensitiveCopyButton

@Composable
internal fun PatchReview(patch: String) {
    var opened by remember(patch) { mutableStateOf(false) }
    val lines = remember(patch) { patch.lines() }
    val files = remember(lines) { lines.count { it.startsWith("+++ b/") } }
    OutlinedButton({ opened = true }) { Text("Review patch") }
    if (!opened) return
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { opened = false },
        title = {
            Text(
                when (files) {
                    0 -> "Private patch"
                    1 -> "Private patch · 1 file"
                    else -> "Private patch · $files files"
                },
            )
        },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(lines) { line ->
                    Text(
                        text = line,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color =
                            when {
                                line.startsWith("@@") -> MaterialTheme.colorScheme.secondary
                                line.startsWith("+") -> MaterialTheme.colorScheme.primary
                                line.startsWith("-") -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                    )
                }
            }
        },
        confirmButton = { TextButton({ opened = false }) { Text("Close") } },
        dismissButton = { GaiaSensitiveCopyButton(patch, "Copy patch", "Private patch") },
    )
}
