package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.ToolFunction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Composable
internal fun WatcherSourceFields(
    draft: WatcherDraft,
    state: WatchersState,
    change: (WatcherDraft) -> Unit,
) {
    state.catalogError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (draft.event) {
        val device = state.devices.find { it.id == draft.device }
        SourceChoice("Device", draft.device, state.devices.associate { it.id to it.name }) {
            if (it != draft.device) change(draft.copy(device = it, source = "", stream = ""))
        }
        val events = device?.supportedEvents.orEmpty().associateWith { it } + device?.eventLabels.orEmpty()
        SourceChoice("Advertised event", draft.source, events) {
            if (it != draft.source) change(draft.copy(source = it, stream = ""))
        }
        OutlinedTextField(
            draft.stream,
            { change(draft.copy(stream = it)) },
            label = { Text("Stream key (optional)") },
            supportingText = { Text("Leave blank for all streams of this event. For example, bench follows the Pi workbench sensor.") },
        )
    } else {
        SourceChoice(
            label = "Function name",
            selected = draft.source,
            options = state.functions.associate { it.name to it.name },
            descriptions = state.functions.associate { it.name to it.description.orEmpty() },
        ) {
            if (it != draft.source) change(draft.copy(source = it, arguments = "{}"))
        }
        val function = state.functions.find { it.name == draft.source }
        function?.description?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        ArgumentFields(function, draft.arguments) { change(draft.copy(arguments = it)) }
    }
}

@Composable
private fun SourceChoice(
    label: String,
    selected: String,
    options: Map<String, String>,
    descriptions: Map<String, String> = emptyMap(),
    choose: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    OutlinedButton(onClick = {
        query = ""
        open = true
    }, modifier = Modifier.fillMaxWidth()) {
        Text(if (selected.isBlank()) label else "$label · ${options[selected] ?: selected}")
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = {
                Column {
                    OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Search") })
                    val matches =
                        options.filter { (id, value) ->
                            id.contains(query, true) || value.contains(query, true) || descriptions[id]?.contains(query, true) == true
                        }
                    if (matches.isEmpty()) Text("No matching options.")
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(matches.keys.toList(), key = { it }) { id ->
                            SourceRow(matches.getValue(id), descriptions[id]) {
                                choose(id)
                                open = false
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun SourceRow(
    name: String,
    description: String?,
    select: () -> Unit,
) {
    TextButton(onClick = select, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            if (!description.isNullOrBlank()) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val jsonNumber = Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?""")

private data class ArgumentField(
    val name: String,
    val schema: JsonObject,
    val required: Boolean,
) {
    val type get() = (schema["type"] as? JsonPrimitive)?.content.orEmpty()
    val label get() = "$name (${if (required) "required" else "optional"})"
    val description get() = (schema["description"] as? JsonPrimitive)?.contentOrNull
    val isScalar get() = type in setOf("string", "integer", "number", "boolean")

    fun choices(): Map<String, String>? {
        val options =
            if (type == "boolean") {
                listOf("true", "false")
            } else {
                (schema["enum"] as? JsonArray)?.map { it.jsonPrimitive.content } ?: return null
            }
        val blank = if (required) emptyMap() else mapOf("" to "Use tool default")
        return blank + options.associateWith { it }
    }

    fun update(
        values: JsonObject,
        input: String,
    ): String {
        val result = values.toMutableMap()
        if (input.isEmpty()) result.remove(name) else result[name] = parse(input)
        return JsonObject(result).toString()
    }

    private fun parse(input: String): JsonPrimitive =
        when (type) {
            "integer" -> input.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(input)
            "number" -> if (jsonNumber.matches(input)) Json.parseToJsonElement(input).jsonPrimitive else JsonPrimitive(input)
            "boolean" -> JsonPrimitive(input == "true")
            else -> JsonPrimitive(input)
        }
}

private fun fieldsFor(schema: JsonObject?): List<ArgumentField> {
    val required = (schema?.get("required") as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
    val properties = schema?.get("properties") as? JsonObject ?: return emptyList()
    return properties.map { (name, field) -> ArgumentField(name, field as? JsonObject ?: JsonObject(emptyMap()), name in required) }
}

private fun supportsFields(
    fields: List<ArgumentField>,
    values: JsonObject,
): Boolean {
    if (fields.isEmpty() || fields.any { !it.isScalar }) return false
    val known = fields.map { it.name }.toSet()
    return values.all { (key, value) -> key in known && value is JsonPrimitive }
}

@Composable
private fun ArgumentFields(
    function: ToolFunction?,
    text: String,
    change: (String) -> Unit,
) {
    val fields = remember(function) { fieldsFor(function?.parameters) }
    val values = remember(text) { runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() }
    val guided = values != null && supportsFields(fields, values)
    var raw by remember(function?.name) { mutableStateOf(false) }
    if (guided || raw) {
        TextButton(onClick = { raw = !raw }, enabled = guided) {
            Text(if (raw) "Use argument fields" else "Edit arguments as JSON")
        }
    }

    if (guided && !raw) {
        fields.forEach { field -> ScalarArgument(field, values, change) }
    } else {
        RawArguments(text, values, fields, change)
    }
}

@Composable
private fun ScalarArgument(
    field: ArgumentField,
    values: JsonObject,
    change: (String) -> Unit,
) {
    val current = values[field.name]?.jsonPrimitive?.contentOrNull.orEmpty()
    val options = field.choices()
    val set: (String) -> Unit = { input -> change(field.update(values, input)) }
    if (options == null) {
        OutlinedTextField(current, set, label = { Text(field.label) })
    } else {
        SourceChoice(field.label, current, options, choose = set)
    }
    field.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun RawArguments(
    text: String,
    values: JsonObject?,
    fields: List<ArgumentField>,
    change: (String) -> Unit,
) {
    OutlinedTextField(text, change, label = { Text("Function arguments (JSON)") })
    val required = fields.filter { it.required }.map { it.name }
    if (values != null && required.any { it !in values }) {
        TextButton(onClick = { change(JsonObject(required.associateWith { JsonNull } + values).toString()) }) {
            Text("Insert missing required keys")
        }
    }
    fields.forEach { Text(it.label, style = MaterialTheme.typography.bodySmall) }
}
