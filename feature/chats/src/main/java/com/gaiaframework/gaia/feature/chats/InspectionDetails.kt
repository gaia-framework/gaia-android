package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.InspectionEvent
import com.gaiaframework.gaia.core.model.RunInspection
import com.gaiaframework.gaia.core.model.RunOperation

internal fun LazyListScope.inspectionDetails(
    run: RunInspection,
    controller: RunInspectorController,
    expanded: Set<String>,
    toggle: (String) -> Unit,
) {
    val diagnostics = run.diagnostics
    if (diagnostics != null && (diagnostics.operations.isNotEmpty() || diagnostics.truncated)) {
        inspectionSection("Execution timing", expanded, toggle, diagnostics.operations.size) {
            if (diagnostics.truncated) item { Hint("Only part of the execution history was retained.") }
            val scale = ExecutionScale(run, diagnostics.operations)
            items(diagnostics.operations) { Operation(it, scale, run.createdAt) }
        }
    }
    run.tree?.let { tree ->
        inspectionSection("Execution tree", expanded, toggle, tree.nodes.size) {
            item {
                if (tree.partial) Hint("Partial tree. Some activity is missing.")
                Text("Combined usage", style = MaterialTheme.typography.titleSmall)
                Usage(tree.usage)
            }
            items(treeRows(tree.nodes)) { TreeNode(it, run.runId, controller::show) }
        }
    }
    timeline(run, controller, expanded, toggle)
}

private fun LazyListScope.timeline(
    run: RunInspection,
    controller: RunInspectorController,
    expanded: Set<String>,
    toggle: (String) -> Unit,
) {
    inspectionSection("Timeline", expanded, toggle, run.timeline.size) {
        if (run.timeline.isEmpty()) item { Hint("No retained events.") }
        val all = "all" in expanded
        val events = run.timeline
        if (events.size > 8 && !all) {
            items(events.take(6)) { Event(it, run, controller::show) }
            item { TextButton(onClick = { toggle("all") }) { Text("Show all ${events.size} events") } }
            item { Event(events.last(), run, controller::show) }
        } else {
            items(events) { Event(it, run, controller::show) }
            if (all) item { TextButton(onClick = { toggle("all") }) { Text("Show fewer events") } }
        }
    }
}

internal fun LazyListScope.inspectionSection(
    title: String,
    expanded: Set<String>,
    toggle: (String) -> Unit,
    count: Int? = null,
    body: LazyListScope.() -> Unit,
) {
    val open = title in expanded
    item(key = title) {
        HorizontalDivider(Modifier.padding(top = 12.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { toggle(title) }
                .semantics {
                    heading()
                    stateDescription = if (open) "Expanded" else "Collapsed"
                }.padding(vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            count?.let { Hint(it.toString()) }
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
    }
    if (open) body()
}

@Composable
private fun Operation(
    entry: RunOperation,
    scale: ExecutionScale,
    start: String,
) {
    var show by remember(entry) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { show = !show }.padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Metric(entry.name ?: entry.kind.displayKey(), entry.durationMs.durationLabel())
        val color = if (entry.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        scale.position(entry)?.let { DurationBar(it, color) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "+${entry.at.since(start).durationLabel()} · ${entry.status.displayKey()}",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = color,
            )
            Icon(if (show) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (show) "Hide details" else "Show details")
        }
        if (show) OperationDetails(entry)
    }
}

@Composable
internal fun DurationBar(
    position: Pair<Float, Float>,
    color: Color,
) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val (offset, width) = position
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val available = (size.width - size.height).coerceAtLeast(0f)
        val origin = Offset(size.height / 2, center.y)
        drawLine(track, origin, origin + Offset(available, 0f), size.height, StrokeCap.Round)
        val from = origin + Offset(offset * available, 0f)
        drawLine(color, from, from + Offset(width * available, 0f), size.height, StrokeCap.Round)
    }
}

@Composable
private fun OperationDetails(entry: RunOperation) {
    Metric("Operation", entry.kind.displayKey())
    Metric("Started", entry.at)
    entry.model?.let { Metric("Model", it) }
    entry.provider?.let { Metric("Provider", it) }
    entry.reason?.let { Metric("Reason", it.displayKey()) }
    entry.httpStatus?.let { Metric("HTTP status", it.toString()) }
    entry.retries?.let { Metric("Retries", it.number()) }
    entry.waitMs?.let { Metric("Retry wait", it.durationLabel()) }
    entry.inputTokens?.let { Metric("Input tokens", it.number()) }
    entry.outputTokens?.let { Metric("Output tokens", it.number()) }
}

@Composable
private fun Event(
    event: InspectionEvent,
    run: RunInspection,
    show: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Metric(event.title, "+${event.at.since(run.createdAt).durationLabel()}")
        event.status?.let { Hint(it.displayKey()) }
        when (event.kind) {
            "reservation" -> Reservation(event)
            "approval" -> event.decidedAt.since(event.at)?.let { Hint("Decision in ${it.durationLabel()}") }
            "subagent" ->
                event.runId?.let { id ->
                    TextButton(onClick = { show(id) }) { Text("Inspect subagent") }
                }
        }
    }
}

@Composable
private fun Reservation(event: InspectionEvent) {
    Hint("Tokens in ${event.usage?.inputTokens.number()} · out ${event.usage?.outputTokens.number()}")
    event.usage?.reportedCostMicroUnits?.let { Hint("Reported · ${it.number()} micro-units") }
    event.usage?.estimatedCostMicroUnits?.let { Hint("Estimated · ${it.number()} micro-units") }
    event.reservedCostMicroUnits?.let { Hint("Budget hold · ${it.number()} micro-units") }
}

@Composable
private fun TreeNode(
    row: TreeRow,
    current: String,
    show: (String) -> Unit,
) {
    val node = row.node
    val selected = node.runId == current
    val label = if (selected) "This run" else "Inspect run"
    Column(
        Modifier.fillMaxWidth().padding(start = (row.depth.coerceAtMost(4) * 12).dp, top = 6.dp, bottom = 6.dp),
    ) {
        Text(node.model ?: "Model unavailable", style = MaterialTheme.typography.titleSmall)
        Hint("${node.status.displayKey()} · ${node.completedAt.since(node.createdAt).durationLabel()}")
        Hint("Tokens in ${node.usage.inputTokens.number()} · out ${node.usage.outputTokens.number()}")
        TextButton(onClick = { show(node.runId) }, enabled = !selected) { Text("$label · ${node.runId.take(8)}") }
    }
}
