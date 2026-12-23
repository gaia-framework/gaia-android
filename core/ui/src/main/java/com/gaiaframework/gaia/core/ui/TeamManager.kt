package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.domain.chat.TeamPresetChange
import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.model.AgentTeamPreset

@Composable
fun TeamManager(
    options: TeamOptions,
    refresh: () -> Unit,
    change: (TeamPresetChange) -> Unit,
) {
    val state = options.state
    var editing by remember(state.generation) { mutableStateOf<AgentTeamPreset?>(null) }
    var deleting by remember(state.generation) { mutableStateOf<AgentTeamPreset?>(null) }
    var query by remember { mutableStateOf("") }
    val matches = state.presets.filter { it.matches(query.trim()) }
    GaiaCatalogGrid(showingDetail = false) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GaiaHeading("Agent Teams", Modifier.weight(1f))
                    if (state.available) {
                        Button(enabled = options.canChange, onClick = {
                            editing = AgentTeamPreset("", "", listOf(newTeamRole()), 0)
                        }) { Text("New team") }
                    }
                }
                Text("Reuse roles and task plans in chat or pin a revision to a workflow. Changes leave existing runs intact.")
                state.error?.let { PresetError(it) }
                if (state.presets.isEmpty()) {
                    TextButton(enabled = !state.saving, onClick = refresh) { Text("Refresh") }
                } else {
                    GaiaCatalogSearch(query, "Search teams", state.saving, { query = it }, refresh)
                }
            }
        }
        val notice = state.emptyMessage(matches)
        if (notice != null) {
            item(span = { GridItemSpan(maxLineSpan) }) { Text(notice, Modifier.padding(horizontal = 20.dp)) }
        } else {
            items(matches, key = { it.id }) { team ->
                TeamCard(team, options.canChange, { editing = team }, { deleting = team })
            }
        }
    }
    editing?.let { team ->
        TeamEditor(team, options, { editing = null }, management = true) { change(TeamPresetChange(it)) }
    }
    deleting?.let { team -> DeleteTeam(team, state, { deleting = null }) { change(TeamPresetChange(team, remove = true)) } }
}

private fun AgentTeamPreset.matches(query: String) =
    name.contains(query, ignoreCase = true) ||
        objective.orEmpty().contains(query, ignoreCase = true) ||
        roles.any { it.name.contains(query, ignoreCase = true) }

private fun TeamPresetState.emptyMessage(matches: List<AgentTeamPreset>): String? =
    when {
        !available && saving -> "Loading teams…"
        !available -> "Team management is unavailable on this server."
        presets.isEmpty() -> "Create a team to save its roles and task plan."
        matches.isEmpty() -> "No teams match your search."
        else -> null
    }

@Composable
private fun TeamCard(
    team: AgentTeamPreset,
    enabled: Boolean,
    edit: () -> Unit,
    delete: () -> Unit,
) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(team.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            val plan =
                when (team.tasks.size) {
                    0 -> "Dynamic plan"
                    1 -> "1 task"
                    else -> "${team.tasks.size} tasks"
                }
            val scope = if (team.projectId == null) "Personal" else "Project"
            Text("$scope · Revision ${team.revision} · $plan", color = MaterialTheme.colorScheme.primary)
            team.strategy?.let { Text("Strategy · ${it.replaceFirstChar(Char::uppercase)}", style = MaterialTheme.typography.labelLarge) }
            if (team.shareKnowledge && team.projectId != null) Text("Reuses project knowledge", style = MaterialTheme.typography.labelLarge)
            team.objective?.let { Text(it, maxLines = 3) }
            Text(team.roles.joinToString(" · ") { it.name }, style = MaterialTheme.typography.bodyMedium)
            FlowRow {
                TextButton(enabled = enabled, onClick = edit) { Text("Edit team") }
                TextButton(enabled = enabled, onClick = delete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
