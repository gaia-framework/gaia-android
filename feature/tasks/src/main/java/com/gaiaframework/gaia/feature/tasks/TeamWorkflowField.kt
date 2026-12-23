package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun setWorkflowTeam(
    node: JsonObject,
    preset: AgentTeamPreset?,
): JsonObject {
    val fields = node.toMutableMap()
    if (preset == null) {
        fields.remove("teamId")
        fields.remove("teamRevision")
    } else {
        fields["teamId"] = JsonPrimitive(preset.id)
        fields["teamRevision"] = JsonPrimitive(preset.revision)
    }
    return JsonObject(fields)
}

private fun JsonObject.teamValue(key: String) = (this[key] as? JsonPrimitive)?.content

@Composable
internal fun TeamWorkflowField(
    node: JsonObject,
    model: WorkflowsViewModel,
    change: (JsonObject) -> Unit,
) {
    val repository = model.teams ?: return
    val project = model.current.selected?.projectId
    val pinned = node.teamValue("teamId")
    val revision = node.teamValue("teamRevision")
    var open by remember(model, project, pinned) { mutableStateOf(pinned != null) }
    WorkflowTeamToggle(pinned, revision, open, { open = !open }) { change(setWorkflowTeam(node, null)) }
    if (!open) return
    val catalog = workflowTeamCatalog(repository, project) ?: return
    WorkflowTeams(TeamPresetState(catalog).presetsFor(project), pinned, revision) { change(setWorkflowTeam(node, it)) }
}

@Composable
internal fun workflowTeamCatalog(
    repository: AgentTeamRepository,
    project: String?,
): AgentTeamCatalog? {
    var retry by remember(repository, project) { mutableIntStateOf(0) }
    val lookup = workflowLookup(repository, project, retry) { repository.catalog() }
    val catalog = lookup.value
    when {
        lookup.failed -> {
            Text("Teams unavailable. Check the server and try again.")
            TextButton(onClick = { retry++ }) { Text("Retry loading teams") }
        }
        catalog == null -> Text("Loading teams…")
        !catalog.enabled || !catalog.supportsCoordination -> Text("This server does not support team steps.")
        else -> return catalog
    }
    return null
}

@Composable
private fun WorkflowTeamToggle(
    pinned: String?,
    revision: String?,
    open: Boolean,
    toggle: () -> Unit,
    remove: () -> Unit,
) {
    if (pinned != null) {
        Text("Agent team · Revision $revision")
        TextButton(onClick = remove) { Text("Remove team") }
    } else {
        TextButton(onClick = toggle) { Text(if (open) "Hide teams" else "Choose an agent team") }
    }
}

@Composable
internal fun WorkflowTeams(
    available: List<AgentTeamPreset>,
    pinned: String?,
    revision: String?,
    label: String = "Agent team",
    select: (AgentTeamPreset) -> Unit,
) {
    val current = available.find { it.id == pinned && it.revision.toString() == revision }
    if (pinned != null && current == null) {
        Text("This team revision is unavailable. Choose a current team or remove the pin.")
    }
    if (available.isEmpty()) {
        Text("Create a team under Create → Agent Teams first.")
        return
    }
    GaiaChoicePicker(
        label,
        current?.id.orEmpty(),
        available.map { GaiaChoice(it.id, it.name, "Revision ${it.revision} · ${it.roles.size} roles") },
    ) { id -> select(available.first { it.id == id }) }
}
