package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal data class WorkflowFocus(
    val id: String,
    val sequence: Int,
)

internal data class OutlineRow(
    val node: GraphNode,
    val detail: String,
    val routes: String,
)

// Newly inserted steps are appended to the document. Show the entry and its routes first.
internal fun WorkflowDiagram.inRouteOrder(): List<GraphNode> {
    val byId = nodes.associateBy { it.id }
    val outgoing = links.groupBy { it.from }
    val visited = mutableSetOf<String>()
    val pending = ArrayDeque<String>()
    pending.add(entry)

    return buildList {
        while (pending.isNotEmpty()) {
            val id = pending.removeFirst()
            if (!visited.add(id)) continue
            byId[id]?.let { add(it) }
            outgoing[id]?.forEach { pending.add(it.to) }
        }
        addAll(nodes.filterNot { it.id in visited })
    }
}

internal fun workflowOutline(
    diagram: WorkflowDiagram,
    groups: List<WorkflowGroup>,
): List<OutlineRow> {
    val nodes = diagram.nodes.associateBy { it.id }
    val links = diagram.links.groupBy { it.from }
    val membership = groups.flatMap { group -> group.nodeIds.map { it to group.label } }.toMap()
    return diagram.inRouteOrder().map { node ->
        val detail = listOfNotNull(node.kind, "Entry".takeIf { node.id == diagram.entry }, membership[node.id]).joinToString(" · ")
        val routes = links[node.id].orEmpty().joinToString("  ·  ") { it.outcome + " → " + (nodes[it.to]?.label ?: it.to) }
        OutlineRow(node, detail, routes)
    }
}

internal fun List<OutlineRow>.matchingOutline(search: String): List<OutlineRow> {
    val query = search.trim()
    return filter { row -> listOf(row.node.label, row.node.id, row.detail).any { it.contains(query, ignoreCase = true) } }
}

@Composable
internal fun GraphCount(
    diagram: WorkflowDiagram,
    visibleSteps: Int,
) {
    val total = diagram.nodes.size
    val links =
        androidx.compose.ui.res
            .pluralStringResource(R.plurals.workflow_connection_count, diagram.links.size, diagram.links.size)
    val hidden = total - visibleSteps
    val summary = if (hidden > 0) stepCountLabel(total) + " · " + hidden + " hidden" else stepCountLabel(total)
    Text(
        summary + " · " + links,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun WorkflowNavigator(
    diagram: WorkflowDiagram,
    groups: List<WorkflowGroup>,
    choose: (String) -> Unit,
    exclude: String? = null,
    compact: Boolean = false,
) {
    var open by remember(exclude) { mutableStateOf(false) }
    StudioAction(if (exclude == null) "Find step" else "Choose destination", Icons.Outlined.Search, compact) { open = true }
    if (!open) return
    var query by remember { mutableStateOf("") }
    val outline = remember(diagram, groups, exclude) { workflowOutline(diagram, groups).filterNot { it.node.id == exclude } }
    val matches = remember(query, outline) { outline.matchingOutline(query) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(if (exclude == null) "Step outline" else "Connect to step") },
        text = {
            Column {
                Field(if (exclude == null) "Find by name, kind or group" else "Find by name, kind or ID", query) { query = it }
                if (matches.isEmpty()) Text("No matching steps.")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp).testTag("workflow-outline-results")) {
                    items(matches, key = { it.node.id }) { row ->
                        ListItem(
                            headlineContent = { Text(row.node.label) },
                            supportingContent = {
                                val detail = if (row.node.label == row.node.id) row.detail else row.detail + " · " + row.node.id
                                Text(listOf(detail, row.routes).filter(String::isNotEmpty).joinToString("\n"))
                            },
                            modifier =
                                Modifier.clickable(role = Role.Button) {
                                    open = false
                                    choose(row.node.id)
                                },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(if (exclude == null) "Close outline" else "Cancel") } },
    )
}

@Composable
internal fun StudioTools(
    selection: StudioSelection,
    groups: List<WorkflowGroup>,
    connection: CanvasConnection,
    compact: Boolean,
    arrange: (WorkflowOrientation) -> Unit,
) {
    WorkflowNavigator(selection.diagram, groups, selection.select, compact = compact)
    if (selection.editable) {
        WorkflowPortMenu(selection, connection, compact)
        LayoutMenu(compact, arrange)
    }
}

@Composable
private fun LayoutMenu(
    compact: Boolean,
    arrange: (WorkflowOrientation) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        StudioAction("Arrange", Icons.Outlined.AccountTree, compact) { open = true }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val directions = listOf(WorkflowOrientation.Across to "Left to right", WorkflowOrientation.Down to "Top to bottom")
            directions.forEach { (direction, label) ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = {
                    open = false
                    arrange(direction)
                })
            }
        }
    }
}
