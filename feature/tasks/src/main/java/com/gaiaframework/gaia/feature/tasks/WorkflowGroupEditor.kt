package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
    documentId: String?,
    graph: JsonObject,
    diagram: WorkflowDiagram,
    editable: Boolean,
    change: (JsonObject) -> Unit,
) {
    if (!editable) return
    val groups = remember(graph) { readWorkflowGroups(graph) }
    var editing by remember(documentId) { mutableStateOf<WorkflowGroup?>(null) }
    TextButton(
        onClick = { editing = WorkflowGroup(UUID.randomUUID().toString(), "", emptyList(), false) },
        enabled = groups.size < 64,
    ) { Text("Add group") }
    groups.forEach { group ->
        TextButton(onClick = { editing = group }) { Text("Edit group " + group.label) }
    }
    val group = editing ?: return
    val available =
        remember(diagram.nodes, groups, group.id) {
            val assigned = groups.filter { it.id != group.id }.flatMap { it.nodeIds }.toSet()
            diagram.nodes.filter { it.id !in assigned }
        }
    GroupDialog(group, available, { editing = null }) { next ->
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
    var query by remember(group.id) { mutableStateOf("") }
    val matches =
        remember(available, query) {
            val term = query.trim()
            available.filter { it.label.contains(term, ignoreCase = true) || it.id.contains(term, ignoreCase = true) }
        }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Step group") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Group name") }, singleLine = true)
                }
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Find steps by name or ID") },
                        singleLine = true,
                    )
                }
                item { Text("${members.size} selected", style = MaterialTheme.typography.labelMedium) }
                if (matches.isEmpty()) item { Text(if (query.isBlank()) "No available steps." else "No matching steps.") }
                items(matches, key = { it.id }) { node ->
                    GroupMemberRow(node, node.id in members) { checked ->
                        members = if (checked) members + node.id else members - node.id
                    }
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

@Composable
private fun GroupMemberRow(
    node: GraphNode,
    selected: Boolean,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = change)
            .semantics { contentDescription = "Include step " + node.id + " in group" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(node.label)
            if (node.id != node.label) Text(node.id, style = MaterialTheme.typography.bodySmall)
        }
    }
}
