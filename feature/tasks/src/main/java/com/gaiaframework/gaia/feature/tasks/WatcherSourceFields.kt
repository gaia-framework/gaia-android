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
import androidx.compose.ui.Modifier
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
        SourceChoice("Function name", draft.source, state.functions.associate { it.name to it.name }) {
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
                    val matches = options.filter { (id, value) -> value.contains(query, true) || id.contains(query, true) }
                    if (matches.isEmpty()) Text("No matching options.")
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(matches.keys.toList(), key = { it }) { id ->
                            TextButton(onClick = {
                                choose(id)
                                open = false
                            }) { Text(matches.getValue(id)) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun ArgumentFields(
    function: ToolFunction?,
    text: String,
    change: (String) -> Unit,
) {
    val schema = function?.parameters
    val fields = schema?.get("properties") as? JsonObject
    val required = (schema?.get("required") as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
    val values = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
    var raw by remember(function?.name) { mutableStateOf(false) }
    val guided =
        !fields.isNullOrEmpty() &&
            fields.values.all {
                (it as? JsonObject)?.get("type")?.jsonPrimitive?.content in listOf("string", "integer", "number", "boolean")
            } &&
            values != null &&
            values.all { (key, value) -> key in fields && value is JsonPrimitive }

    if (guided || raw) {
        TextButton(onClick = { raw = !raw }, enabled = !raw || guided) {
            Text(if (raw) "Use argument fields" else "Edit arguments as JSON")
        }
    }
    if (raw || !guided || fields == null || values == null) {
        OutlinedTextField(text, change, label = { Text("Function arguments (JSON)") })
        if (values != null && required.any { it !in values }) {
            TextButton(onClick = { change(JsonObject(required.associateWith { JsonNull } + values).toString()) }) {
                Text("Insert missing required keys")
            }
        }
        fields?.forEach { (key, _) ->
            Text("$key (${if (key in required) "required" else "optional"})", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    fields.forEach { (key, definition) ->
        val field = definition as JsonObject
        val type = field.getValue("type").jsonPrimitive.content
        val label = "$key (${if (key in required) "required" else "optional"})"
        val options = if (type == "boolean") listOf("true", "false") else (field["enum"] as? JsonArray)?.map { it.jsonPrimitive.content }
        val current = values[key]?.jsonPrimitive?.contentOrNull.orEmpty()
        val set: (String) -> Unit = { input ->
            val next = values.toMutableMap()
            if (input.isEmpty()) {
                next.remove(key)
            } else {
                next[key] =
                    when (type) {
                        "integer" -> input.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(input)
                        "number" -> input.toDoubleOrNull()?.takeIf { it.isFinite() }?.let(::JsonPrimitive) ?: JsonPrimitive(input)
                        "boolean" -> JsonPrimitive(input == "true")
                        else -> JsonPrimitive(input)
                    }
            }
            change(JsonObject(next).toString())
        }
        if (options == null) {
            OutlinedTextField(current, set, label = { Text(label) })
        } else {
            SourceChoice(
                label,
                current,
                (if (key in required) emptyMap() else mapOf("" to "Use tool default")) + options.associateWith { it },
                set,
            )
        }
        field["description"]?.jsonPrimitive?.contentOrNull?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
