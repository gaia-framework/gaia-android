package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.pluralStringResource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

internal data class WorkflowGroup(
    val id: String,
    val label: String,
    val nodeIds: List<String>,
    val collapsed: Boolean,
)

internal fun readWorkflowGroups(graph: JsonObject): List<WorkflowGroup> =
    (graph["groups"] as? JsonArray).orEmpty().mapNotNull { value ->
        val group = value as? JsonObject ?: return@mapNotNull null
        val id = (group["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
        val label = (group["label"] as? JsonPrimitive)?.content ?: id
        val members = (group["nodeIds"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        WorkflowGroup(id, label, members, (group["collapsed"] as? JsonPrimitive)?.booleanOrNull == true)
    }

internal fun setGroupCollapsed(
    graph: JsonObject,
    id: String,
    collapsed: Boolean,
): JsonObject =
    editGroups(graph) { group ->
        if (group["id"] == JsonPrimitive(id)) JsonObject(group + ("collapsed" to JsonPrimitive(collapsed))) else group
    }

internal fun removeGroupMember(
    graph: JsonObject,
    id: String,
): JsonObject =
    editGroups(graph) { group ->
        val members = group["nodeIds"] as? JsonArray ?: return@editGroups group
        JsonObject(group + ("nodeIds" to JsonArray(members.filterNot { it == JsonPrimitive(id) })))
    }

private fun editGroups(
    graph: JsonObject,
    change: (JsonObject) -> JsonObject,
): JsonObject {
    val groups = graph["groups"] as? JsonArray ?: return graph
    return JsonObject(graph + ("groups" to JsonArray(groups.map { if (it is JsonObject) change(it) else it })))
}

internal data class GroupedDiagram(
    val diagram: WorkflowDiagram,
    val groupByCard: Map<String, String>,
)

private fun nextGroupCard(
    id: String,
    occupied: MutableSet<String>,
): String {
    var card = "group/" + id
    while (!occupied.add(card)) card += "/"
    return card
}

internal fun groupDiagram(
    base: WorkflowDiagram,
    groups: List<WorkflowGroup>,
): GroupedDiagram {
    val assigned = mutableMapOf<String, String>()
    val cards = mutableListOf<GraphNode>()
    val aliases = mutableMapOf<String, String>()
    val occupied = base.nodes.mapTo(mutableSetOf()) { it.id }
    for (group in groups.filter { it.collapsed }) {
        val members = base.nodes.filter { it.id in group.nodeIds && it.id !in assigned }
        if (members.isEmpty()) continue
        val card = nextGroupCard(group.id, occupied)
        aliases[card] = group.id
        members.forEach { assigned[it.id] = card }
        cards += GraphNode(card, "Group", group.label, members.first().position, groupSize = members.size)
    }
    val edges = base.links.map { it.copy(from = assigned[it.from] ?: it.from, to = assigned[it.to] ?: it.to) }.filter { it.from != it.to }
    val diagram = WorkflowDiagram(base.nodes.filter { it.id !in assigned } + cards, edges, assigned[base.entry] ?: base.entry)
    return GroupedDiagram(diagram, aliases)
}

@Composable
internal fun WorkflowGroupControls(
    groups: List<WorkflowGroup>,
    toggle: (WorkflowGroup) -> Unit,
) {
    if (groups.isEmpty()) return
    for (group in groups) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { toggle(group) }) {
                Text((if (group.collapsed) "Expand " else "Collapse ") + group.label)
            }
            Text(stepCountLabel(group.nodeIds.size))
        }
    }
}

@Composable
internal fun stepCountLabel(count: Int): String = pluralStringResource(R.plurals.workflow_step_count, count, count)
