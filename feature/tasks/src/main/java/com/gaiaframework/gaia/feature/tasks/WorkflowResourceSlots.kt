package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Composable
internal fun WorkflowResourceSlots(
    raw: String,
    directory: WorkflowResourceDirectory?,
    change: (String) -> Unit,
) {
    val resources = remember(raw) { runCatching { WorkflowGraphEditor.parse(raw) }.getOrNull() } ?: return
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("account") }
    for ((slot, value) in resources) {
        val binding = value as? JsonObject ?: continue
        val type = (binding["kind"] as? JsonPrimitive)?.content.orEmpty()
        val target = (binding["resourceId"] as? JsonPrimitive)?.content.orEmpty()
        Text("slot:" + slot + " · " + type + " · " + target)
        TextButton(onClick = { change(WorkflowGraphEditor.show(JsonObject(resources - slot))) }) { Text("Remove slot " + slot) }
    }
    Field("Slot name", name) { name = it }
    Choices(listOf("account" to "Account", "device" to "Device"), kind) { kind = it }
    var source by remember(kind) { mutableStateOf(if (kind == "device") "device" else "github-installation") }
    if (kind == "account") {
        Choices(
            listOf("github-installation" to "GitHub", "spotify-account" to "Spotify", "mcp-connection" to "MCP"),
            source,
        ) { source = it }
    }
    var resourceId by remember(kind, source) { mutableStateOf("") }
    ResourceChoices(source, directory, resourceId) { resourceId = it.id }
    Field("Bound resource ID", resourceId) { resourceId = it }
    val key = name.trim()
    val valid = key.isNotBlank() && !key.startsWith("slot:") && resourceId.isNotBlank()
    TextButton(onClick = {
        val binding =
            buildJsonObject {
                put("kind", kind)
                put("resourceId", resourceId.trim())
            }
        change(WorkflowGraphEditor.show(JsonObject(resources + (key to binding))))
        name = ""
        resourceId = ""
    }, enabled = valid) { Text("Set resource binding") }
}
