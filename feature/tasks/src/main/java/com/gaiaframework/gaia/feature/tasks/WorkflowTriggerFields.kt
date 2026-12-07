package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

@Composable
internal fun TriggerSourceFields(
    raw: String,
    model: WorkflowsViewModel,
    change: (String) -> Unit,
) {
    val source = runCatching { WorkflowGraphEditor.parse(raw) }.getOrNull() ?: return
    val kind = source["kind"]?.jsonPrimitive?.content ?: return

    fun put(
        key: String,
        value: JsonPrimitive?,
    ) {
        val fields = if (value == null) source - key else source + (key to value)
        change(WorkflowGraphEditor.show(JsonObject(fields)))
    }
    TriggerReferencePicker(kind, source, model) { change(WorkflowGraphEditor.show(it)) }
    triggerFields(kind).forEach { (key, label) ->
        Field(label, source[key]?.jsonPrimitive?.content.orEmpty()) { value -> put(key, triggerValue(key, value)) }
    }
    if (kind == "watcher") {
        Choices(listOf("per-match" to "One run per match", "per-item" to "One run per item"), source["mode"]?.jsonPrimitive?.content) {
            put("mode", JsonPrimitive(it))
        }
    }
}

private fun triggerValue(
    key: String,
    value: String,
): JsonPrimitive? =
    if (key == "catchUpLimit") {
        value.toIntOrNull()?.let(::JsonPrimitive)
    } else {
        value.takeIf(String::isNotEmpty)?.let(::JsonPrimitive)
    }

private fun triggerFields(kind: String): List<Pair<String, String>> =
    when (kind) {
        "watcher" -> listOf("id" to "Watcher ID")
        "schedule" -> listOf("recurrenceRule" to "Cron expression", "timezone" to "IANA time zone", "catchUpLimit" to "Catch-up limit")
        "device_event" -> listOf("id" to "Device ID", "event" to "Advertised event", "streamKey" to "Stream key")
        "github_webhook" ->
            listOf(
                "installationId" to "GitHub installation ID",
                "repositoryId" to "GitHub repository ID",
                "repository" to "Repository",
                "action" to "Pull request action",
            )
        else -> listOf("id" to "Webhook source ID")
    }

@Composable
internal fun TriggerMappings(
    raw: String,
    change: (String) -> Unit,
) {
    val fields = runCatching { WorkflowGraphEditor.parse(raw) }.getOrNull() ?: return
    var name by remember { mutableStateOf("") }
    var path by remember { mutableStateOf("") }
    fields.forEach { (field, value) ->
        val steps = (value as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        Text(field + " ← " + steps.joinToString("."))
        TextButton(onClick = { change(WorkflowGraphEditor.show(JsonObject(fields - field))) }) { Text("Remove " + field) }
    }
    Field("Workflow input field", name) { name = it }
    Field("Source field path (one key per line)", path) { path = it }
    TextButton(onClick = {
        val segments = JsonArray(path.lines().filter { it.isNotBlank() }.map(::JsonPrimitive))
        change(WorkflowGraphEditor.show(JsonObject(fields + (name.trim() to segments))))
        name = ""
        path = ""
    }, enabled = name.isNotBlank() && path.isNotBlank()) { Text("Add input mapping") }
}

@Composable
private fun TriggerReferencePicker(
    kind: String,
    source: JsonObject,
    model: WorkflowsViewModel,
    change: (JsonObject) -> Unit,
) {
    val directory = model.resourceDirectory
    val projectId = model.current.selected?.projectId
    val id = (source["id"] as? JsonPrimitive)?.content
    when (kind) {
        "watcher" ->
            if (directory != null) {
                ResourcePicker("Choose watcher", "watcher/" + projectId, id, { directory.projectWatchers(projectId) }) {
                    change(JsonObject(source + ("id" to JsonPrimitive(it.id))))
                }
            }
        "device_event" -> {
            ResourceChoices("device", directory, id, "Choose device") { selected ->
                val updated = if (selected.id == id) source else JsonObject(source - "event" - "streamKey")
                change(JsonObject(updated + ("id" to JsonPrimitive(selected.id))))
            }
            DeviceOptions(directory, id, "event", (source["event"] as? JsonPrimitive)?.content) {
                change(
                    JsonObject(
                        source + ("event" to JsonPrimitive(it)),
                    ),
                )
            }
        }
        "github_webhook" -> GithubTriggerPicker(source, directory, change)
    }
}

@Composable
private fun GithubTriggerPicker(
    source: JsonObject,
    directory: WorkflowResourceDirectory?,
    change: (JsonObject) -> Unit,
) {
    val installation = (source["installationId"] as? JsonPrimitive)?.content
    ResourceChoices("github-installation", directory, installation, "Choose GitHub installation") {
        val updated = if (it.id == installation) source else JsonObject(source - "repository" - "repositoryId")
        change(JsonObject(updated + ("installationId" to JsonPrimitive(it.id))))
    }
    if (!installation.isNullOrBlank() && directory != null) {
        val current = (source["repositoryId"] as? JsonPrimitive)?.content
        ResourcePicker("Choose GitHub repository", installation, current, { directory.repositories(installation) }) {
            change(JsonObject(source + mapOf("repositoryId" to JsonPrimitive(it.id), "repository" to JsonPrimitive(it.label))))
        }
    }
}
