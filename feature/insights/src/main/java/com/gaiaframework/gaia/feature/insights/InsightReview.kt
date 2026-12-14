package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.insights.InsightDiagnostics
import com.gaiaframework.gaia.core.model.insights.InsightHistoryItem
import com.gaiaframework.gaia.core.model.insights.InsightHistoryPreview

@Composable
internal fun HistoryPanel(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    val reason = state.historyBlocker()
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Past commitments · ${state.scopeName}")
            Text("Review open commitments from the last 30 days. Only selected items go to the inbox. No alerts are sent.")
            if (reason != null) Text(reason, style = MaterialTheme.typography.bodySmall)
            OutlinedButton({ dispatch(InsightsAction.PreviewHistory) }, enabled = !state.busy && reason == null) {
                Text("Review past commitments")
            }
        }
    }
}

private fun InsightsUiState.scopeAllowed(grants: List<String>) =
    (scope.projectId == null || "project:${scope.projectId}" in grants) &&
        (scope.assistantId == null || "assistant:${scope.assistantId}" in grants)

internal fun InsightsUiState.historyBlocker(): String? {
    val settings = settings ?: return "No settings available."
    val grants = settings.preferences.sources
    val hasMemory = "memory" in grants || "learned" in grants
    return when {
        settings.status.shadow -> "Unavailable in testing mode."
        !collecting -> "Enable insights and resume checks to review past commitments."
        !scopeAllowed(grants) -> "Allow access to this destination first."
        !hasMemory -> "Allow saved or learned memories first."
        "commitment" !in settings.preferences.categories -> "Turn on commitment insights first."
        else -> null
    }
}

@Composable
internal fun HistoryDialog(
    preview: InsightHistoryPreview,
    busy: Boolean,
    close: () -> Unit,
    dispatch: (InsightsAction) -> Unit,
) {
    var ids by remember(preview.previewId) { mutableStateOf(emptySet<String>()) }
    ReviewDialog(
        title = "Past commitments",
        close = close,
        actions = {
            TextButton(close, enabled = !busy) { Text(if (preview.items.isEmpty()) "Close" else "Cancel") }
            if (preview.items.isNotEmpty()) {
                Button({ dispatch(InsightsAction.ImportHistory(ids)) }, enabled = ids.isNotEmpty() && !busy) {
                    Text("Add to inbox (${ids.size})")
                }
            }
        },
    ) {
        if (preview.items.isEmpty()) {
            item { Text("No eligible commitments found in the last 30 days.") }
        } else {
            item { Text("Choose what to add to your inbox. This won't create reminders or send alerts.") }
            items(preview.items) { row ->
                HistoryOption(row, row.id in ids, !busy) { selected ->
                    ids = if (selected) ids + row.id else ids - row.id
                }
            }
            item { Text("Preview expires ${preview.expiresAt.readableTime()}", style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun ReviewDialog(
    title: String,
    close: () -> Unit,
    actions: @Composable () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier =
                Modifier
                    .padding(16.dp)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .semantics { paneTitle = title },
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle(title)
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { actions() }
            }
        }
    }
}

@Composable
private fun HistoryOption(
    row: InsightHistoryItem,
    checked: Boolean,
    enabled: Boolean,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox, onValueChange = change).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked, null, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(row.title, style = MaterialTheme.typography.titleSmall)
            Text(row.summary)
            Text("${row.source.titleCase()} · ${row.observedAt.readableTime()}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun DiagnosticsDialog(
    info: InsightDiagnostics,
    names: Map<String, String>,
    close: () -> Unit,
) {
    ReviewDialog(
        title = "Insight activity",
        close = close,
        actions = { TextButton(close) { Text("Done") } },
    ) {
        item {
            Text("Last check: ${info.lastSweepAt?.readableTime() ?: "No checks yet"}")
            Text("Pending checks: ${info.pending}")
            if (info.staleLease) Text("A check has stalled. GAIA will retry.", color = MaterialTheme.colorScheme.error)
            Text("Model requests: ${info.modelRequests}")
            Text("Interruptions: ${info.interruptions}")
        }
        item { SectionTitle("Sources") }
        if (info.sources.isEmpty()) item { Text("No source checks recorded.") }
        items(info.sources) { source ->
            Column {
                Text(
                    names[source.source] ?: source.source.substringBefore(':').titleCase(),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text("${source.status.titleCase()} · ${source.checkedAt.readableTime()}")
                source.retryAt?.let { Text("Next attempt ${it.readableTime()}") }
            }
        }
    }
}
