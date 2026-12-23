package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.domain.features.ConnectedDeviceRepository
import com.gaiaframework.gaia.core.domain.features.IntegrationRepository
import com.gaiaframework.gaia.core.domain.features.McpRepository
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject

data class WorkflowResourceChoice(
    val id: String,
    val label: String,
    val actions: List<String> = emptyList(),
    val events: Map<String, String> = emptyMap(),
)

class WorkflowResourceDirectory
    @Inject
    constructor(
        private val integrations: IntegrationRepository,
        private val mcp: McpRepository,
        private val devices: ConnectedDeviceRepository,
        private val projects: com.gaiaframework.gaia.core.domain.features.ProjectsRepository,
        private val watchers: com.gaiaframework.gaia.core.domain.features.WatcherRepository,
    ) {
        suspend fun choices(source: String): List<WorkflowResourceChoice> =
            when (source) {
                "device" -> deviceChoices()
                "project" -> projects.list().map { WorkflowResourceChoice(it.id, it.name) }
                "model" -> projects.models().map { WorkflowResourceChoice(it.id, it.name) }
                "assistant" -> projects.assistants().map { WorkflowResourceChoice(it.id, it.name) }
                "mcp-connection" -> mcp.list().endpoints.map { WorkflowResourceChoice(it.id, it.label) }
                "github-installation" -> githubInstallations()
                "spotify-account" -> spotifyAccounts()
                else -> emptyList()
            }

        suspend fun projectWatchers(projectId: String?) =
            watchers
                .list()
                .filter { workflowWatcherVisible(it.projectId, it.engine, projectId) }
                .map { WorkflowResourceChoice(it.id, it.name) }

        private suspend fun githubInstallations() =
            integrations.githubInstallations(linkedOnly = true).map {
                WorkflowResourceChoice(
                    it.id,
                    it.accountLogin ?: it.id,
                )
            }

        suspend fun repositories(installation: String) =
            integrations.githubRepositories(installation).map {
                WorkflowResourceChoice(it.id, it.fullName)
            }

        private suspend fun deviceChoices() =
            devices.devices().filter { workflowDeviceAvailable(it.trusted, it.status, it.revokedAt) }.map { device ->
                val events = device.supportedEvents.associateWith { device.eventLabels[it] ?: it }
                WorkflowResourceChoice(device.id, device.name, device.supportedActions, events)
            }

        private suspend fun spotifyAccounts() =
            integrations
                .accounts()
                .filter { it.provider == "spotify" && it.connected && !it.reconnectRequired }
                .mapNotNull { account -> account.providerAccountId?.let { WorkflowResourceChoice(it, account.displayName) } }
    }

@Composable
internal fun ResourceChoices(
    source: String?,
    directory: WorkflowResourceDirectory?,
    current: String?,
    label: String = "Browse connected resources",
    choose: (WorkflowResourceChoice) -> Unit,
) {
    if (source != null &&
        source != "manual" &&
        directory != null
    ) {
        ResourcePicker(label, source, current, { directory.choices(source) }, choose)
    }
}

@Composable
internal fun ResourcePicker(
    label: String,
    source: String,
    current: String?,
    load: suspend () -> List<WorkflowResourceChoice>,
    choose: (WorkflowResourceChoice) -> Unit,
) {
    var open by remember(source) { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) { Text(if (open) "Close resource picker" else label) }
    if (!open) return
    var retry by remember(source) { mutableIntStateOf(0) }
    val entries = workflowLookup(source, retry) { load() }
    when {
        entries.failed -> TextButton(onClick = { retry++ }) { Text("Retry resource list") }
        entries.value == null -> Text("Loading resources…")
        entries.value.isEmpty() -> Text("No matching resources.")
        else -> Choices(entries.value.map { it.id to it.label }, current) { id -> entries.value.find { it.id == id }?.let(choose) }
    }
}

@Composable
internal fun WorkflowNodeResources(
    node: JsonObject,
    directory: WorkflowResourceDirectory?,
    accountSource: String?,
    change: (JsonObject) -> Unit,
) {
    fun assign(
        key: String,
        id: String,
    ) = change(JsonObject(node + (key to JsonPrimitive(id))))
    when ((node["kind"] as? JsonPrimitive)?.content) {
        "agent" -> for ((field, source) in listOf("assistantId" to "assistant", "model" to "model")) {
            ResourceChoices(source, directory, (node[field] as? JsonPrimitive)?.content, "Choose " + source) { assign(field, it.id) }
        }
        "device" -> {
            val id = (node["deviceId"] as? JsonPrimitive)?.content
            ResourceChoices("device", directory, id, "Choose device") { change(selectWorkflowDevice(node, it)) }
            DeviceOptions(directory, id, "action", (node["action"] as? JsonPrimitive)?.content) { assign("action", it) }
        }
        "tool" ->
            ResourceChoices(
                accountSource,
                directory,
                (node["accountSlot"] as? JsonPrimitive)?.content,
            ) { assign("accountSlot", it.id) }
    }
}

internal fun selectWorkflowDevice(
    node: JsonObject,
    device: WorkflowResourceChoice,
): JsonObject {
    val deviceId = JsonPrimitive(device.id)
    if (node["deviceId"] == deviceId) return node
    val updated = node.toMutableMap()
    updated["deviceId"] = deviceId
    if ((node["action"] as? JsonPrimitive)?.content !in device.actions) updated["action"] = JsonPrimitive("")
    return JsonObject(updated)
}

@Composable
internal fun DeviceOptions(
    directory: WorkflowResourceDirectory?,
    id: String?,
    kind: String,
    selected: String?,
    choose: (String) -> Unit,
) {
    if (id.isNullOrBlank() || directory == null) return
    val device = workflowLookup(id, directory) { directory.choices("device").find { it.id == id } }.value ?: return
    val values = if (kind == "event") device.events.toList() else device.actions.map { it to it }
    Choices(values, selected, choose)
}

internal fun workflowDeviceAvailable(
    trusted: Boolean,
    status: String,
    revokedAt: String?,
) = trusted && revokedAt == null && !status.equals("revoked", ignoreCase = true)

internal fun workflowWatcherVisible(
    projectId: String?,
    engine: String?,
    parentProject: String?,
) = projectId == parentProject && engine != "device_rule"
