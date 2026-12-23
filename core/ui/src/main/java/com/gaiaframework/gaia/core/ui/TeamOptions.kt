package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.chat.TeamPresetChange
import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.TeamChoice

data class TeamOptions(
    val state: TeamPresetState,
    val assistants: List<Assistant>,
    val enabled: Boolean,
    val choice: TeamChoice?,
    val editable: Boolean,
    val projectId: String? = null,
    val models: List<CatalogModel> = emptyList(),
    val requestModels: (() -> Unit)? = null,
) {
    val mode get() =
        when {
            choice != null -> "team"
            enabled -> "standard"
            else -> "off"
        }
    val canChange get() = editable && !state.saving
    val modeName get() = if (mode == "team" && !state.available) "Agent Teams unavailable" else mode
    val available get() = state.presetsFor(projectId)
    val selected get() = available.firstOrNull { it.id == choice?.presetId }
}

@Composable
fun TeamDelegationSettings(
    options: TeamOptions,
    onChange: (TeamPresetChange) -> Unit,
    onSelect: (Boolean, TeamChoice?) -> Unit,
) {
    val modes =
        listOf(
            GaiaChoice("off", "Off", "Work directly with this assistant."),
            GaiaChoice("standard", "Subagents", "Delegate independent tasks with separate histories and approvals."),
            GaiaChoice("team", "Agent Teams", "Coordinate specialists with a shared plan, dependencies and reviewed results."),
        )
    val visible = if (options.state.available) modes else modes.dropLast(1)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GaiaChoicePicker("Agent delegation", options.modeName, visible, options.canChange) {
            if (it != options.mode) onSelect(it != "off", if (it == "team") TeamChoice() else null)
        }
        if (options.choice != null && options.state.available) {
            Text(
                "Specialists share a plan and review results. Extra model calls may increase usage.",
                style = MaterialTheme.typography.bodySmall,
            )
            PresetControls(options, onChange) { onSelect(true, it) }
        } else if (options.choice != null) {
            Text("Team settings are unavailable. Check the server or choose another mode.")
        } else {
            Text(modes.first { it.id == options.mode }.detail, style = MaterialTheme.typography.bodySmall)
        }
        options.state.error?.let { PresetError(it) }
    }
}

@Composable
private fun PresetControls(
    options: TeamOptions,
    onChange: (TeamPresetChange) -> Unit,
    onSelect: (TeamChoice) -> Unit,
) {
    val state = options.state
    var edit by remember { mutableStateOf<AgentTeamPreset?>(null) }
    var delete by remember { mutableStateOf<AgentTeamPreset?>(null) }
    var request by remember { mutableStateOf<Long?>(null) }
    val current = options.selected
    LaunchedEffect(state.generation) {
        if (request != null && request != state.generation) {
            request = null
            edit = null
            delete = null
            state.receipt?.takeIf { it != options.choice }?.let(onSelect)
        }
    }
    TeamChoicePicker(options.available, options.choice?.presetId, options.canChange, onSelect)
    current?.let { SelectedTeam(it, options) }
    FlowRow {
        TextButton(enabled = options.canChange, onClick = { edit = AgentTeamPreset("", "", listOf(newTeamRole()), 0) }) {
            Text("New team")
        }
        if (current != null) {
            TextButton(enabled = options.canChange, onClick = { edit = current }) {
                Text(if (state.catalog?.supportsCoordination == true) "Edit team" else "Edit roles")
            }
            TextButton(enabled = options.canChange, onClick = { delete = current }) { Text("Delete") }
        }
    }
    edit?.let { preset ->
        TeamEditor(preset, options, {
            edit = null
            request = null
        }) {
            request = state.generation
            onChange(TeamPresetChange(it))
        }
    }
    delete?.let { preset ->
        DeleteTeam(preset, state, {
            delete = null
            request = null
        }) {
            request = state.generation
            onChange(TeamPresetChange(preset, remove = true))
        }
    }
}

private fun AgentTeamRole.assistantLabel(assistants: List<Assistant>): String {
    if (assistantId == null) return "Default assistant"
    return assistants.firstOrNull { it.id == assistantId }?.name ?: "Unavailable assistant"
}

@Composable
private fun SelectedTeam(
    current: AgentTeamPreset,
    options: TeamOptions,
) {
    if (current.shareKnowledge && current.projectId != null) {
        Text("Project knowledge enabled", style = MaterialTheme.typography.labelLarge)
    }
    if (current.tasks.isNotEmpty()) {
        Text("${current.tasks.size} tasks · Revision ${current.revision}", style = MaterialTheme.typography.labelLarge)
        current.objective?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
    current.roles.forEach { role ->
        Text("${role.name} · ${role.assistantLabel(options.assistants)}", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun TeamChoicePicker(
    presets: List<AgentTeamPreset>,
    selected: String?,
    enabled: Boolean,
    onSelect: (TeamChoice) -> Unit,
) {
    val choices = presets.map { preset -> GaiaChoice(preset.id, preset.name, preset.roles.joinToString(" · ") { it.name }) }
    val unavailable = selected != null && choices.none { it.id == selected }
    GaiaChoicePicker(
        "Team",
        if (unavailable) "Saved team unavailable" else selected.orEmpty(),
        listOf(GaiaChoice("", "Let the lead choose roles")) + choices,
        enabled,
    ) { onSelect(TeamChoice(it.ifBlank { null })) }
    if (unavailable) PresetError("Choose an available team before starting new work.")
}

@Composable
internal fun PresetError(text: String) {
    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun DeleteTeam(
    preset: AgentTeamPreset,
    state: TeamPresetState,
    dismiss: () -> Unit,
    submit: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.saving) dismiss() },
        title = { Text("Delete ${preset.name}?") },
        text = {
            Column {
                Text("The lead will choose roles here. Other chats and assistants may need a new selection. Existing plans stay available.")
                state.error?.let { PresetError(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = !state.saving, onClick = submit) {
                Text("Delete team", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !state.saving) { Text("Cancel") } },
    )
}
