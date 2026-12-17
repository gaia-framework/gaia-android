package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.AssignmentRoutine
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.PlanSource
import com.gaiaframework.gaia.core.model.activity.RoutineVersion

@Composable
internal fun VersionedRoutine(
    routine: AssignmentRoutine,
    briefing: ActivityBriefing,
    state: ActivityState,
    planner: ActivityPlanner,
) {
    val version = routine.version ?: return
    var restore by remember(routine.id, briefing.revision) { mutableStateOf<RoutineVersion?>(null) }
    if (routine.enabled && state.canDelegate) {
        if (routine.parameters.isEmpty()) {
            StageButton("Use routine", PlanSource.Routine(routine.id), state, planner, primary = true)
        } else {
            Button({ planner.openRoutine(routine, use = true) }, enabled = state.canAct, modifier = Modifier.fillMaxWidth()) {
                Text("Use routine")
            }
        }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton({ planner.openRoutine(routine, use = false) }, enabled = state.canAct) { Text("Edit routine") }
        if (routine.history.isNotEmpty()) {
            TextButton({ restore = routine.history.first() }, enabled = state.canAct) { Text("Version history") }
        }
    }
    restore?.let { previous ->
        RestoreVersion(routine, previous, { restore = it }) {
            restore = null
            planner.change(briefing, BriefingAction.RestoreRoutine(routine.id, version, previous.version))
        }
    }
}

@Composable
private fun RestoreVersion(
    routine: AssignmentRoutine,
    selected: RoutineVersion,
    select: (RoutineVersion?) -> Unit,
    restore: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { select(null) },
        title = { Text("Restore a version") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Supporting("Restore the name, defaults and availability as a new version. Current assignments stay unchanged.")
                routine.history.forEach { version ->
                    val active = selected.version == version.version
                    Row(
                        Modifier.fillMaxWidth().selectable(active, role = Role.RadioButton) { select(version) }.padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(active, onClick = null)
                        Text("Version ${version.version} · ${version.title}")
                    }
                    if (selected == version) VersionDetails(version)
                }
            }
        },
        confirmButton = { TextButton(restore) { Text("Restore version ${selected.version}") } },
        dismissButton = { TextButton({ select(null) }) { Text("Cancel") } },
    )
}

@Composable
private fun VersionDetails(version: RoutineVersion) {
    version.enabled?.let { Supporting(if (it) "Available to use" else "Disabled") }
    version.parameters?.let { parameters ->
        val defaults = parameters.filterNot { it.value.isNullOrBlank() }
        if (defaults.isEmpty()) Supporting("No saved defaults")
        defaults.forEach { Supporting("${it.label} · ${it.value}") }
    }
}

@Composable
internal fun RoutineDetails(
    routine: AssignmentRoutine,
    state: ActivityState,
    model: ActivityViewModel,
) {
    HorizontalDivider()
    SectionTitle("Steps")
    routine.steps.forEachIndexed { index, step -> Text("${index + 1}. $step") }
    if (routine.executions.isEmpty()) return
    HorizontalDivider()
    SectionTitle("Recent assignments")
    routine.executions.forEach { entry ->
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = state.canAct, role = Role.Button, onClickLabel = "Open assignment") {
                    model.open(entry.assignmentId)
                }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Supporting("Version ${entry.version} · ${entry.status.label()}")
                Supporting(entry.updatedAt.localTime())
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
        }
    }
}
