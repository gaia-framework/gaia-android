package com.gaiaframework.gaia.feature.tasks

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

internal object WorkflowGraphEditor {
    private val printer = Json { prettyPrint = true }
    val empty =
        parse("""{"schemaVersion":1,"entry":"result","nodes":[{"id":"result","kind":"output","value":{"from":"input"}}],"edges":[]}""")

    fun parse(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject

    fun show(value: JsonElement): String = printer.encodeToString(JsonElement.serializer(), value)

    fun targets(graph: JsonObject) =
        graph.getValue("nodes").jsonArray.map {
            it.jsonObject
                .getValue("id")
                .jsonPrimitive.content
        }

    private val templates =
        mapOf(
            "agent" to """{"prompt":{"literal":"Summarize the input."},"tools":[]}""",
            "notification" to """{"title":{"literal":"Workflow update"},"body":{"literal":"Ready for review."}}""",
            "condition" to """{"when":{"literal":true}}""",
            "decision" to """{"prompt":"Continue this workflow?"}""",
            "tool" to """{"function":{"kind":"registered","name":""},"arguments":{},"requireApproval":true}""",
            "device" to """{"deviceId":"","action":"","arguments":{}}""",
            "timer" to """{"delayMs":60000}""",
            "subworkflow" to """{"workflowId":"","version":1,"input":{"from":"input"}}""",
            "parallel" to """{"branches":[{"id":"first","workflowId":"","version":1,"input":{"from":"input"}}],
                    "join":"all","maxConcurrency":1}""",
            "forEach" to """{"items":{"from":"input"},"workflowId":"","version":1,"maxConcurrency":1}""",
            "transform" to """{"value":{"from":"input"}}""",
            "output" to """{"value":{"from":"input"}}""",
        )

    val supportedKinds get() = templates.keys

    fun node(kind: String): JsonObject {
        val template = templates.getValue(kind)
        return buildJsonObject {
            parse(template).forEach { (name, value) -> put(name, value) }
            put("kind", kind)
            put("id", "$kind-" + UUID.randomUUID().toString().take(8))
        }
    }

    fun insert(
        graph: JsonObject,
        step: JsonObject,
        target: String,
    ): JsonObject {
        val id = step.getValue("id").jsonPrimitive.content
        val ids = targets(graph)
        require(target in ids && id !in ids) { "Choose an existing target and a unique step ID." }
        val inserted = JsonObject(graph + ("nodes" to JsonArray(graph.getValue("nodes").jsonArray + step)))
        val positioned = WorkflowGraphLayout.placeInsertion(graph, inserted, target, id)
        if (step["kind"] == JsonPrimitive("output")) return positioned
        val edges =
            graph.getValue("edges").jsonArray.map { edge ->
                if (edge.jsonObject["to"] == JsonPrimitive(target)) JsonObject(edge.jsonObject + ("to" to JsonPrimitive(id))) else edge
            }
        val links =
            outcomes(step).map { outcome ->
                buildJsonObject {
                    put("id", UUID.randomUUID().toString())
                    put("from", id)
                    put("outcome", outcome)
                    put("to", target)
                }
            }
        val entry = if (graph["entry"] == JsonPrimitive(target)) JsonPrimitive(id) else graph.getValue("entry")
        return JsonObject(
            positioned +
                mapOf(
                    "edges" to JsonArray(edges + links),
                    "entry" to entry,
                ),
        )
    }

    internal fun outcomes(node: JsonObject): List<String> =
        when (node.getValue("kind").jsonPrimitive.content) {
            "output" -> emptyList()
            "condition" -> listOf("true", "false")
            "decision" -> if ("timeoutMs" in node) listOf("approve", "reject", "timeout") else listOf("approve", "reject")
            else -> listOf("success")
        }

    fun connect(
        graph: JsonObject,
        edgeId: String,
        target: String,
    ): JsonObject {
        require(target in targets(graph)) { "Select a destination step." }
        val edges =
            graph.getValue("edges").jsonArray.map { item ->
                val edge = item.jsonObject
                if (edge["id"] != JsonPrimitive(edgeId)) return@map item
                require(edge["from"] != JsonPrimitive(target)) { "A step cannot connect to itself." }
                JsonObject(edge + ("to" to JsonPrimitive(target)))
            }
        return JsonObject(graph + ("edges" to JsonArray(edges)))
    }
}
