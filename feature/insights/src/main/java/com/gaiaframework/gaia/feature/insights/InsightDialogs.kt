package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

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
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Inbox · ${state.scopeName}")
                    Text(preview.description)
                    Text(
                        when {
                            preview.action == "create_reminder" -> "Confirming starts a new chat for reminder approval."
                            preview.requiresApproval -> "You may need to approve the final step in the chat."
                            else -> "Runs after you confirm."
                        },
                    )
                    Text("Expires ${preview.expiresAt.readableTime()}")
                }
            },
            confirmButton = { Button({ dispatch(InsightsAction.Confirm) }, enabled = !state.busy) { Text("Confirm") } },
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
