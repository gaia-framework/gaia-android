package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.InsightPreview

@Composable
internal fun InsightDialogs(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
    navigate: (String, String?) -> Unit,
) {
    val close = { dispatch(InsightsAction.Back) }
    state.history?.let { HistoryDialog(it, state.busy, close, dispatch) }
    state.diagnostics?.let { info ->
        val names =
            state.settings
                ?.sources
                .orEmpty()
                .associate { it.id to it.label }
        DiagnosticsDialog(info, names, close)
    }
    state.preview?.let { preview ->
        AlertDialog(
            onDismissRequest = close,
            title = { Text(preview.title) },
            text = { PreviewBody(state, preview) },
            confirmButton = { Button({ dispatch(InsightsAction.Confirm(preview.id)) }, enabled = !state.busy) { Text("Confirm") } },
            dismissButton = { OutlinedButton(close, enabled = !state.busy) { Text("Cancel") } },
        )
    }
    state.receipt?.let { receipt ->
        AlertDialog(
            onDismissRequest = close,
            title = { Text("Action · ${receipt.status.titleCase()}") },
            text = { Text(receipt.summary, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(close) { Text("Done") } },
            dismissButton = {
                receipt.conversationId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,160}")) }?.let { id ->
                    TextButton({
                        close()
                        navigate("chat/$id", null)
                    }) { Text("Open chat") }
                }
            },
        )
    }
}

@Composable
private fun PreviewBody(
    state: InsightsUiState,
    preview: InsightPreview,
) {
    val source = state.reviewPage?.label ?: state.feed.name
    val raw = preview.parametersJson
    val description = raw?.let { preview.description.removeSuffix("\n\n$it") } ?: preview.description
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("$source · ${state.scopeName}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(description)
        Text(
            when {
                preview.action == "create_reminder" -> "Confirming starts a new chat for reminder approval."
                preview.requiresApproval -> "You may need to approve the final step in the chat."
                else -> "Runs after you confirm."
            },
            style = MaterialTheme.typography.titleSmall,
        )
        Text("Expires ${preview.expiresAt.readableTime()}", style = MaterialTheme.typography.bodySmall)
        if (raw != null) PreviewParameters(preview.id, raw)
    }
}

@Composable
private fun PreviewParameters(
    previewId: String,
    raw: String,
) {
    var expanded by remember(previewId, raw) { mutableStateOf(false) }
    Surface(
        onClick = { expanded = !expanded },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (expanded) "Hide parameters" else "Exact parameters (JSON)",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
            )
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
    }
    if (expanded) {
        SelectionContainer {
            Text(raw, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}
