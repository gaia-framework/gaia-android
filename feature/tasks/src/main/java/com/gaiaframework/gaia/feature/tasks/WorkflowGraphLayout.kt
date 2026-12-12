package com.gaiaframework.gaia.feature.tasks

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

internal data class GraphPoint(
    val x: Float,
    val y: Float,
)

internal data class GraphNode(
    val id: String,
    val kind: String,
    val label: String,
    val position: GraphPoint,
    val groupSize: Int? = null,
)

internal data class GraphLink(
    val id: String,
    val from: String,
    val outcome: String,
    val to: String,
)

internal data class WorkflowDiagram(
    val nodes: List<GraphNode>,
    val links: List<GraphLink>,
    val entry: String,
)

internal enum class WorkflowOrientation { Across, Down }

internal fun Map<String, GraphPoint>.oriented(direction: WorkflowOrientation): Map<String, GraphPoint> =
    if (direction ==
        WorkflowOrientation.Across
    ) {
        this
    } else {
        mapValues { (_, point) -> GraphPoint(point.y / 132f * 196f, point.x / 250f * 120f) }
    }

internal object WorkflowGraphLayout {
    fun diagram(
        graph: JsonObject,
        direction: WorkflowOrientation = WorkflowOrientation.Across,
    ): WorkflowDiagram {
        val entry = graph["entry"]?.jsonPrimitive?.content.orEmpty()
        val nodes = graph.getValue("nodes").jsonArray.map { it.jsonObject }
        val links =
            graph.getValue("edges").jsonArray.map {
                val edge = it.jsonObject
                GraphLink(edge.string("id"), edge.string("from"), edge.string("outcome"), edge.string("to"))
            }
        val ids = nodes.map { it.string("id") }
        val layout = graph["layout"] as? JsonObject
        val fallbackDirection = if (layout.isNullOrEmpty()) direction else WorkflowOrientation.Across
        val positions = workflowPositions(ids, links, entry).oriented(fallbackDirection)
        val offset = layoutOffset(layout, positions)
        val rendered =
            nodes.map { node ->
                val id = node.string("id")
                val base = positions.getValue(id)
                val position = savedPoint(layout?.get(id) as? JsonObject) ?: GraphPoint(base.x + offset.x, base.y + offset.y)
                GraphNode(id, node.string("kind"), node.displayLabel(id), position)
            }
        return WorkflowDiagram(rendered, links, entry)
    }

    fun arrange(
        graph: JsonObject,
        direction: WorkflowOrientation = WorkflowOrientation.Across,
    ): JsonObject {
        val diagram = diagram(graph)
        val positions = workflowPositions(diagram.nodes.map { it.id }, diagram.links, diagram.entry).oriented(direction)
        val layout = (graph["layout"] as? JsonObject).orEmpty().toMutableMap()
        for ((id, point) in positions) {
            layout[id] =
                JsonObject((layout[id] as? JsonObject).orEmpty() + mapOf("x" to JsonPrimitive(point.x), "y" to JsonPrimitive(point.y)))
        }
        return JsonObject(graph + ("layout" to JsonObject(layout)))
    }

    fun placeInsertion(
        original: JsonObject,
        inserted: JsonObject,
        target: String,
        id: String,
    ): JsonObject {
        val layout = (original["layout"] as? JsonObject)?.takeIf { it.isNotEmpty() } ?: return inserted
        val nodes = diagram(original).nodes
        val anchor = nodes.first { it.id == target }.position
        val x = anchor.x - 250f
        val column = nodes.map { it.position }.filter { kotlin.math.abs(it.x - x) < 196f }.sortedBy { it.y }
        var y = anchor.y
        for (point in column) {
            if (kotlin.math.abs(point.y - y) < 120f) y = point.y + 132f
        }

        val positions = layout.toMutableMap()
        for (node in nodes) {
            if (savedPoint(positions[node.id] as? JsonObject) == null) {
                positions[node.id] =
                    buildJsonObject {
                        put("x", node.position.x)
                        put("y", node.position.y)
                    }
            }
        }
        positions[id] =
            buildJsonObject {
                put("x", x)
                put("y", y)
            }
        return JsonObject(inserted + ("layout" to JsonObject(positions)))
    }

    private fun savedPoint(value: JsonObject?): GraphPoint? {
        val x = (value?.get("x") as? JsonPrimitive)?.floatOrNull ?: return null
        val y = (value["y"] as? JsonPrimitive)?.floatOrNull ?: return null
        return GraphPoint(x, y).takeIf { x.isFinite() && y.isFinite() }
    }

    private fun layoutOffset(
        layout: JsonObject?,
        positions: Map<String, GraphPoint>,
    ): GraphPoint =
        layout.orEmpty().entries.firstNotNullOfOrNull { (id, value) ->
            val saved = savedPoint(value as? JsonObject) ?: return@firstNotNullOfOrNull null
            positions[id]?.let { GraphPoint(saved.x - it.x, saved.y - it.y) }
        } ?: GraphPoint(0f, 0f)

    fun move(
        graph: JsonObject,
        id: String,
        point: GraphPoint,
        displayed: WorkflowDiagram = diagram(graph),
    ): JsonObject {
        require(point.x.isFinite() && point.y.isFinite() && id in WorkflowGraphEditor.targets(graph))
        val layout = (graph["layout"] as? JsonObject).orEmpty().toMutableMap()
        for (node in displayed.nodes) {
            val saved = layout[node.id] as? JsonObject
            if (node.id != id && savedPoint(saved) != null) continue
            val target = if (node.id == id) point else node.position
            layout[node.id] = JsonObject(saved.orEmpty() + mapOf("x" to JsonPrimitive(target.x), "y" to JsonPrimitive(target.y)))
        }
        return JsonObject(graph + ("layout" to JsonObject(layout)))
    }

    fun replaceNode(
        graph: JsonObject,
        id: String,
        replacement: JsonObject,
    ): JsonObject {
        val nodes = graph.getValue("nodes").jsonArray
        val old = nodes.single { it.jsonObject.string("id") == id }.jsonObject
        require(replacement.string("id") == id && replacement.string("kind") == old.string("kind")) { "Keep the step ID and kind." }
        return JsonObject(graph + ("nodes" to JsonArray(nodes.map { if (it == old) replacement else it })))
    }

    fun link(
        graph: JsonObject,
        from: String,
        outcome: String,
        to: String,
    ): JsonObject {
        val nodes = diagram(graph).nodes
        require(from != to && nodes.any { it.id == from } && nodes.any { it.id == to }) { "Choose two distinct steps." }
        val edges = graph.getValue("edges").jsonArray
        val match = edges.firstOrNull { it.jsonObject.string("from") == from && it.jsonObject.string("outcome") == outcome }
        if (match != null) return WorkflowGraphEditor.connect(graph, match.jsonObject.string("id"), to)
        val edge =
            buildJsonObject {
                put("id", UUID.randomUUID().toString())
                put("from", from)
                put("outcome", outcome)
                put("to", to)
            }
        return JsonObject(graph + ("edges" to JsonArray(edges + edge)))
    }

    fun removeNode(
        graph: JsonObject,
        id: String,
    ): JsonObject {
        val nodes = graph.getValue("nodes").jsonArray.filter { it.jsonObject.string("id") != id }
        val edges = graph.getValue("edges").jsonArray.filter { it.jsonObject.string("from") != id && it.jsonObject.string("to") != id }
        val layout = (graph["layout"] as? JsonObject).orEmpty() - id
        val entry =
            if (graph.string("entry") == id) {
                nodes
                    .firstOrNull()
                    ?.jsonObject
                    ?.string("id")
                    .orEmpty()
            } else {
                graph.string("entry")
            }
        return JsonObject(
            removeGroupMember(graph, id) +
                mapOf(
                    "nodes" to JsonArray(nodes),
                    "edges" to JsonArray(edges),
                    "layout" to JsonObject(layout),
                    "entry" to JsonPrimitive(entry),
                ),
        )
    }

    private fun JsonObject.displayLabel(id: String): String {
        val label = (get("label") as? JsonPrimitive)?.content
        if (!label.isNullOrBlank()) return label
        if (string("kind") == "decision") {
            val prompt = get("prompt") as? JsonPrimitive
            if (prompt?.isString == true && prompt.content.isNotBlank()) return prompt.content
        }
        return if (id == "result" && string("kind") == "output") "Return result" else id
    }

    private fun JsonObject.string(field: String): String = getValue(field).jsonPrimitive.content
}
