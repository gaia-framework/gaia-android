package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import kotlinx.serialization.json.JsonPrimitive

internal fun List<TemplateSlot>.pairedTeamRevisions(steps: Int): Map<TemplateSlot, TemplateSlot> {
    val fields = filter { it.path.size == 3 && it.path.first() == "nodes" && it.path.last() in setOf("teamId", "teamRevision") }
    return fields.groupBy { it.path[1] }.entries.associate { (index, slots) ->
        require(index.toInt() in 0 until steps && slots.size == 2)
        val team = slots.single { it.path.last() == "teamId" && it.type == "string" }
        val revision = slots.single { it.path.last() == "teamRevision" && it.type == "number" }
        team to revision
    }
}

internal fun WorkflowTemplatePreview.readyToImport(
    values: TemplateValues,
    catalog: AgentTeamCatalog?,
): Boolean {
    if (values.bindings.size != slots.size) return false
    if (teamRevisions.isEmpty()) return true
    if (catalog?.enabled != true || !catalog.supportsCoordination) return false
    val teams = TeamPresetState(catalog).presetsFor(values.project)
    return teamRevisions.all { (team, revision) ->
        teams.any {
            values.bindings[team.id] == JsonPrimitive(it.id) && values.bindings[revision.id] == JsonPrimitive(it.revision)
        }
    }
}

internal fun TemplateValues.pin(
    team: TemplateSlot,
    revision: TemplateSlot,
    preset: AgentTeamPreset,
) {
    bindings[team.id] = JsonPrimitive(preset.id)
    bindings[revision.id] = JsonPrimitive(preset.revision)
}

@Composable
internal fun importTeamCatalog(
    preview: WorkflowTemplatePreview,
    model: WorkflowsViewModel,
    values: TemplateValues,
): AgentTeamCatalog? {
    if (preview.teamRevisions.isEmpty()) return null
    val directory = model.resourceDirectory
    if (directory != null) {
        val valid = projectPicker(directory, values.project) { values.chooseProject(preview, it) }
        if (!valid) return null
    }
    val repository = model.teams ?: return null
    return workflowTeamCatalog(repository, values.project)
}

@Composable
private fun projectPicker(
    directory: WorkflowResourceDirectory,
    project: String?,
    select: (String?) -> Unit,
): Boolean {
    var retry by remember { mutableIntStateOf(0) }
    val result = workflowLookup(directory, retry) { directory.choices("project") }
    val choices = result.value
    val valid = project == null || choices.orEmpty().any { it.id == project }
    when {
        result.failed -> TextButton(onClick = { retry++ }) { Text("Retry loading projects") }
        choices == null -> Text("Loading projects…")
        else -> {
            val options = listOf(GaiaChoice("", "Personal")) + choices.map { GaiaChoice(it.id, it.label) }
            val selected = if (valid) project.orEmpty() else "Choose another project"
            GaiaChoicePicker("Import into", selected, options) { select(it.ifBlank { null }) }
            Text("Changing the project clears the selected teams. Each step uses the revision you choose.")
        }
    }
    return valid
}

@Composable
internal fun TemplateTeam(
    slot: TemplateSlot,
    revision: TemplateSlot,
    values: TemplateValues,
    catalog: AgentTeamCatalog?,
) {
    if (catalog == null) return
    val saved = (values.bindings[slot.id] as? JsonPrimitive)?.content
    val version = (values.bindings[revision.id] as? JsonPrimitive)?.content
    val title = slot.label.removeSuffix(" · teamId")
    val available = TeamPresetState(catalog).presetsFor(values.project)
    WorkflowTeams(available, saved, version, "$title · Agent team") { values.pin(slot, revision, it) }
    if (version != null) Text("Pinned revision $version")
}
