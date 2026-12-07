package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID

internal fun saveWorkflowGroup(
    graph: JsonObject,
    updated: WorkflowGroup,
): JsonObject {
    val groups = (graph["groups"] as? JsonArray).orEmpty()
    val old = groups.filterIsInstance<JsonObject>().find { it["id"] == JsonPrimitive(updated.id) }
    val replacement =
        JsonObject(
            old.orEmpty() +
                mapOf(
                    "id" to JsonPrimitive(updated.id),
                    "label" to JsonPrimitive(updated.label.trim()),
                    "nodeIds" to JsonArray(updated.nodeIds.map(::JsonPrimitive)),
                    "collapsed" to JsonPrimitive(updated.collapsed),
                ),
        )
    val next = if (old == null) groups + replacement else groups.map { if (it == old) replacement else it }
    return JsonObject(graph + ("groups" to JsonArray(next)))
}

@Composable
internal fun GroupAuthoring(
    graph: JsonObject,
    diagram: WorkflowDiagram,
    editable: Boolean,
    change: (JsonObject) -> Unit,
) {
    if (!editable) return
    val groups = remember(graph) { readWorkflowGroups(graph) }
    var editing by remember { mutableStateOf<WorkflowGroup?>(null) }
    TextButton(onClick = { editing = WorkflowGroup(UUID.randomUUID().toString(), "", emptyList(), false) }) { Text("Add group") }
    groups.forEach { group ->
        TextButton(onClick = { editing = group }) { Text("Edit group " + group.label) }
    }
    val group = editing ?: return
    val assigned = groups.filter { it.id != group.id }.flatMap { it.nodeIds }.toSet()
    GroupDialog(group, diagram.nodes.filter { it.id !in assigned }, { editing = null }) { next ->
        change(saveWorkflowGroup(graph, next))
        editing = null
    }
}

@Composable
private fun GroupDialog(
    group: WorkflowGroup,
    available: List<GraphNode>,
    close: () -> Unit,
    save: (WorkflowGroup) -> Unit,
) {
    var label by remember(group.id) { mutableStateOf(group.label) }
    var members by remember(group.id) { mutableStateOf(group.nodeIds.toSet()) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Presentation group") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Field("Group name", label) { label = it }
                available.forEach { node ->
                    FilterChip(
                        modifier = Modifier.semantics { contentDescription = "Include step " + node.id + " in group" },
                        selected =
                            node.id in members,
                        onClick = {
                            members = if (node.id in members) members - node.id else members + node.id
                        },
                        label = { Text(node.label) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { save(group.copy(label = label.trim(), nodeIds = members.toList())) },
                enabled =
                    label.isNotBlank() && label.trim().length <= 160,
            ) { Text("Save group") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}
