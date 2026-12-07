package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

private fun obj(vararg fields: Pair<String, JsonElement>) = JsonObject(mapOf(*fields))

private val inputReference = obj("from" to JsonPrimitive("input"))

@Composable
internal fun StepFields(
    node: JsonObject,
    stepIds: List<String>,
    model: WorkflowsViewModel,
    change: (JsonObject) -> Unit,
) {
    fun set(
        key: String,
        value: JsonElement,
    ) {
        change(JsonObject(node + (key to value)))
    }
    val kind = node.getValue("kind").jsonPrimitive.content
    Field("Step label", (node["label"] as? JsonPrimitive)?.content.orEmpty()) { set("label", JsonPrimitive(it)) }
    when (kind) {
        "condition" -> ValueMapping("Condition", node["when"], stepIds) { set("when", it) }
        "output", "transform" -> ValueMapping("Value", node["value"], stepIds) { set("value", it) }
        "decision" -> {
            OptionalTextField("Decision prompt", "prompt", node, change)
            NumberSetting("Decision timeout in milliseconds", "timeoutMs", node, change)
        }
        "subworkflow", "forEach" -> ChildInputFields(node, stepIds, model, change)
        "parallel" -> {
            ParallelBranches(node, stepIds, model, change)
            NumberSetting("Maximum concurrent children", "maxConcurrency", node, change)
            Choices(
                listOf("all" to "Wait for all", "any" to "Wait for any"),
                node["join"]?.jsonPrimitive?.content,
            ) { set("join", JsonPrimitive(it)) }
        }
        "timer" -> NumberSetting("Delay in milliseconds", "delayMs", node, change)
        else -> ExternalStepFields(node, stepIds, change)
    }
}

@Composable
private fun ExternalStepFields(
    node: JsonObject,
    stepIds: List<String>,
    change: (JsonObject) -> Unit,
) {
    fun set(
        key: String,
        value: JsonElement,
    ) = change(JsonObject(node + (key to value)))
    when (node["kind"]?.jsonPrimitive?.content) {
        "agent" -> {
            ValueMapping("Agent prompt", node["prompt"], stepIds) { set("prompt", it) }
            OptionalTextField("Model", "model", node, change)
            OptionalTextField("Assistant ID", "assistantId", node, change)
            JsonSetting("Allowed tools", "tools", node, change)
            JsonSetting("Agent result schema", "resultSchema", node, change)
        }
        "tool" -> {
            Choices(
                listOf("true" to "Require approval", "false" to "Use tool policy"),
                (node["requireApproval"] as? JsonPrimitive)?.content,
            ) {
                set(
                    "requireApproval",
                    JsonPrimitive(
                        it == "true",
                    ),
                )
            }
            OptionalTextField("Account slot or ID", "accountSlot", node, change)
            ArgumentMappings(node, stepIds) { set("arguments", it) }
        }
        "device" -> {
            OptionalTextField("Device slot or ID", "deviceId", node, change)
            OptionalTextField("Device action", "action", node, change)
            ArgumentMappings(node, stepIds) { set("arguments", it) }
        }
        "notification" -> for (key in listOf("title", "body")) ValueMapping(key, node[key], stepIds) { set(key, it) }
    }
    JsonSetting("Retry policy", "retry", node, change)
}

@Composable
private fun OptionalTextField(
    label: String,
    key: String,
    node: JsonObject,
    change: (JsonObject) -> Unit,
) {
    Field(label, (node[key] as? JsonPrimitive)?.content.orEmpty()) {
        change(if (it.isEmpty()) JsonObject(node - key) else JsonObject(node + (key to JsonPrimitive(it))))
    }
}

@Composable
private fun JsonSetting(
    label: String,
    key: String,
    node: JsonObject,
    change: (JsonObject) -> Unit,
) {
    var raw by remember(node["id"], key, node[key]) { mutableStateOf(node[key]?.let(WorkflowGraphEditor::show).orEmpty()) }
    Field(label, raw) { raw = it }
    val value = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
    TextButton(onClick = {
        change(
            if (value ==
                null
            ) {
                JsonObject(node - key)
            } else {
                JsonObject(node + (key to value))
            },
        )
    }, enabled = value != null || raw.isBlank()) {
        Text(
            "Apply " + label.lowercase(),
        )
    }
}

@Composable
private fun ArgumentMappings(
    node: JsonObject,
    stepIds: List<String>,
    change: (JsonObject) -> Unit,
) {
    val arguments = node["arguments"] as? JsonObject ?: JsonObject(emptyMap())
    var newName by remember(node["id"]) { mutableStateOf("") }
    for ((key, value) in arguments) {
        androidx.compose.runtime.key(key) {
            ValueMapping(key, value, stepIds) { change(JsonObject(arguments + (key to it))) }
            TextButton(onClick = { change(JsonObject(arguments - key)) }) { Text("Remove argument " + key) }
        }
    }
    Field("Argument name", newName) { newName = it }
    TextButton(
        onClick = {
            change(JsonObject(arguments + (newName.trim() to inputReference)))
            newName = ""
        },
        enabled = newName.isNotBlank() && newName.trim() !in arguments,
    ) { Text("Add argument") }
}

@Composable
internal fun ValueMapping(
    label: String,
    value: JsonElement?,
    stepIds: List<String>,
    change: (JsonObject) -> Unit,
) {
    val expression = value as? JsonObject ?: inputReference
    val mode = expressionMode(expression)
    Text(label, style = MaterialTheme.typography.labelLarge)
    Choices(listOf("literal" to "Literal", "input" to "Workflow input", "step" to "Step output", "op" to "Expression"), mode) { next ->
        change(defaultExpression(next, stepIds))
    }
    when (mode) {
        "literal" -> {
            var raw by remember(expression) { mutableStateOf(expression["literal"]?.toString() ?: "null") }
            Field(label + " JSON value", raw) { raw = it }
            val parsed = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
            TextButton(onClick = { parsed?.let { change(obj("literal" to it)) } }, enabled = parsed != null) { Text("Set literal") }
        }
        "op" -> {
            val options = listOf("eq", "lt", "gt", "and", "or", "not")
            Choices(options.map { it to it }, expression.getValue("op").jsonPrimitive.content) {
                change(
                    JsonObject(
                        expression + ("op" to JsonPrimitive(it)),
                    ),
                )
            }
            JsonSetting("Expression arguments", "args", expression, change)
        }
        else -> {
            if (mode ==
                "step"
            ) {
                Choices(stepIds.map { it to it }, expression["nodeId"]?.jsonPrimitive?.content) {
                    change(
                        JsonObject(
                            expression + ("nodeId" to JsonPrimitive(it)),
                        ),
                    )
                }
            }
            val path = (expression["path"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
            var pathText by remember(expression["from"], expression["nodeId"], path) { mutableStateOf(path.joinToString("\n")) }
            Field(label + " field path (one key per line)", pathText) { pathText = it }
            TextButton(onClick = {
                change(
                    JsonObject(
                        expression + ("path" to JsonArray(pathText.lines().filter(String::isNotEmpty).map(::JsonPrimitive))),
                    ),
                )
            }) { Text("Apply field path") }
        }
    }
}

private fun expressionMode(expression: JsonObject): String =
    when {
        "literal" in expression -> "literal"
        "op" in expression -> "op"
        else -> expression["from"]?.jsonPrimitive?.content ?: "input"
    }

private fun defaultExpression(
    mode: String,
    stepIds: List<String>,
): JsonObject =
    when (mode) {
        "literal" -> obj("literal" to JsonPrimitive(""))
        "step" -> obj("from" to JsonPrimitive("step"), "nodeId" to JsonPrimitive(stepIds.firstOrNull().orEmpty()))
        "op" -> obj("op" to JsonPrimitive("eq"), "args" to JsonArray(listOf(inputReference, obj("literal" to JsonPrimitive("")))))
        else -> inputReference
    }

private fun childInputKey(kind: String) = if (kind == "forEach") "items" else "input"

@Composable
private fun NumberSetting(
    label: String,
    key: String,
    node: JsonObject,
    change: (JsonObject) -> Unit,
) {
    var text by remember(node["id"], key, node[key]) { mutableStateOf((node[key] as? JsonPrimitive)?.content.orEmpty()) }
    Field(label, text) { next ->
        text = next
        val number = next.toLongOrNull()
        val fields = if (number == null) node - key else node + (key to JsonPrimitive(number))
        change(JsonObject(fields))
    }
}

@Composable
private fun ChildInputFields(
    node: JsonObject,
    stepIds: List<String>,
    model: WorkflowsViewModel,
    change: (JsonObject) -> Unit,
) {
    val kind = node.getValue("kind").jsonPrimitive.content
    ChildWorkflowPicker(node, model, change)
    if (kind == "forEach") NumberSetting("Maximum concurrent children", "maxConcurrency", node, change)
    val key = childInputKey(kind)
    ValueMapping(key, node[key], stepIds) { change(JsonObject(node + (key to it))) }
}
