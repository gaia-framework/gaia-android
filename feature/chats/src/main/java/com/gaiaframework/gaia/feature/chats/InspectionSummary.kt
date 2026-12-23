package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.RunFeedback
import com.gaiaframework.gaia.core.model.RunInspection
import com.gaiaframework.gaia.core.model.RunUsage
import com.gaiaframework.gaia.core.ui.GaiaCopyButton
import kotlinx.serialization.json.JsonPrimitive

@Composable
internal fun Summary(
    run: RunInspection,
    busy: Boolean,
    rate: (RunFeedback) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Headline(run)
        if (run.usage.missingTokenReports?.let { it > 0L } == true) Hint("Partial token totals. Some counts are unavailable.")
        if (run.gaps.isNotEmpty()) Hint("Incomplete history · " + run.gaps.joinToString { it.displayKey() })
        run.diagnostics?.warnings?.forEach { Hint(it.displayKey()) }
        if (run.canRate) Feedback(run.feedback, busy, rate)
    }
}

@Composable
private fun Headline(run: RunInspection) {
    val elapsed = run.completedAt.since(run.createdAt)
    val wait = remember(run) { run.approvalWait() }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                run.statusDetail?.displayKey() ?: run.status.displayKey(),
                style = MaterialTheme.typography.labelLarge,
                color = if (run.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Text(run.model ?: "Model unavailable", style = MaterialTheme.typography.titleMedium)
            if (run.team != null) Hint("Lead run · team totals appear under Team usage and cost.")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NumberTile("Elapsed", elapsed.durationLabel())
                NumberTile("Input tokens", run.usage.inputTokens.number())
                NumberTile("Output tokens", run.usage.outputTokens.number())
            }
            if (wait != null && elapsed != null) {
                Metric("Approval wait", wait.durationLabel())
                Metric("Other time", (elapsed - wait).durationLabel())
            }
        }
    }
}

@Composable
internal fun NumberTile(
    label: String,
    value: String,
) {
    Column {
        Hint(label)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Feedback(
    feedback: RunFeedback?,
    busy: Boolean,
    rate: (RunFeedback) -> Unit,
) {
    var showReasons by remember { mutableStateOf(false) }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Was this helpful?", style = MaterialTheme.typography.labelLarge)
        FilterChip(
            selected = feedback?.rating == "positive",
            enabled = !busy,
            onClick = { rate(RunFeedback("positive")) },
            label = { Text("Yes") },
            leadingIcon = { Icon(Icons.Outlined.ThumbUp, null) },
        )
        Box {
            FilterChip(
                selected = feedback?.rating == "negative",
                enabled = !busy,
                onClick = { showReasons = true },
                label = { Text("No") },
                leadingIcon = { Icon(Icons.Outlined.ThumbDown, null) },
            )
            DropdownMenu(expanded = showReasons, onDismissRequest = { showReasons = false }) {
                reasons.forEach { (key, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            showReasons = false
                            rate(RunFeedback("negative", key))
                        },
                    )
                }
            }
        }
    }
    feedback?.reason?.let { reasons[it] }?.let { Hint(it) }
}

private val reasons =
    mapOf(
        "incorrect" to "Incorrect answer",
        "wrong_tool" to "Wrong tool",
        "incomplete" to "Incomplete task",
        "slow" to "Too slow",
        "instructions" to "Missed instructions",
        "other" to "Other",
    )

internal fun LazyListScope.usageAndContext(
    run: RunInspection,
    controller: RunInspectorController,
    busy: Boolean,
    expanded: Set<String>,
    toggle: (String) -> Unit,
) {
    inspectionSection("Usage and cost", expanded, toggle) { item { Usage(run.usage) } }
    run.versions?.let { versions ->
        val labels = versions.labels()
        if (labels.isNotEmpty()) {
            inspectionSection("Versions", expanded, toggle) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Hint("Revision identifiers for this run.")
                        labels.forEach { (label, value) -> Identifier(label, value) }
                    }
                }
            }
        }
    }
    inspectionSection("Context and identifiers", expanded, toggle) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                run.origin?.let { Metric("Origin", it.displayKey()) }
                Metric("Started", run.createdAt)
                run.completedAt?.let { Metric("Finished", it) }
                run.context.scope?.let { Metric("Scope", it.displayKey()) }
                Metric("History messages", run.context.historyMessages.number())
                Metric("Available tools", run.context.availableTools.number())
                Metric("Memory claims", run.context.memoryClaims.number())
                Metric("Compactions", run.context.compactions.number())
                Metric("Count skips", run.context.contextCountingSkips.number())
                run.diagnostics?.context?.forEach { (key, count) -> Metric(key.displayKey(), count.number()) }
                Identifier("Run ID", run.runId)
                run.admissionTraceId?.let {
                    Identifier("Admission trace ID", it)
                    Identifier("Loki query", "{service_name=~\".+\"} | gaia_run_id = " + JsonPrimitive(run.runId))
                }
            }
        }
    }
    item {
        Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = controller::export, enabled = !busy) {
                Icon(Icons.Outlined.Download, null)
                Text("Export evaluation sample", Modifier.padding(start = 8.dp))
            }
            Hint("Saves a sanitized JSON sample. Review it before sharing.")
        }
    }
}

@Composable
private fun Identifier(
    label: String,
    value: String,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Hint(label)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
        GaiaCopyButton(value, "Copy $label")
    }
}

@Composable
internal fun Usage(usage: RunUsage) {
    Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric("Model reservations", usage.reservations.number())
        Metric("Input tokens", usage.inputTokens.number())
        Metric("Cached input", usage.cachedInputTokens.number())
        Metric("Output tokens", usage.outputTokens.number())
        Metric("Reasoning output", usage.reasoningOutputTokens.number())
        Metric("Incomplete token reports", usage.missingTokenReports.number())
        Hint("Cached and reasoning tokens are included in the totals. A dash means unavailable.")
        Metric("Reported cost", usage.reportedCostMicroUnits.number())
        Metric("Estimated cost", usage.estimatedCostMicroUnits.number())
        Metric("Unpriced reservations", usage.unpriced.number())
        Hint("Costs are in micro-units. Estimates exclude reported charges. Budget holds are not charges.")
    }
}

@Composable
internal fun Metric(
    label: String,
    value: String,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.widthIn(max = 148.dp), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
