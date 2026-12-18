package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.AdviceSource
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.AssignmentRoutine
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.PlanSource

internal fun LazyListScope.routines(
    briefing: ActivityBriefing,
    state: ActivityState,
    model: ActivityViewModel,
) {
    item { ActivityCard { LearningSwitch(briefing, state.canAct, model.planner) } }
    item {
        SectionTitle("Saved routines")
        if (briefing.routines.isEmpty()) Supporting("Open a completed assignment and choose Save as routine.")
    }
    items(briefing.routines, key = { it.id }) { routine -> RoutineCard(routine, briefing, state, model) }
    if (briefing.learning) {
        if (briefing.suggestions.isNotEmpty()) item { SectionTitle("Suggested routines") }
        items(briefing.suggestions) { offer ->
            ActivityCard {
                SectionTitle(offer.title)
                Text(offer.detail)
                TextButton({ model.open(offer.assignmentId) }, enabled = state.canAct) { Text("Review to save as routine") }
            }
        }
        item {
            SectionTitle("Outcome history")
            if (briefing.lessons.isEmpty()) Supporting("Lessons from new assignments will appear here.")
        }
        items(briefing.lessons, key = { it.id }) { lesson ->
            ActivityCard {
                SectionTitle(lesson.title)
                Text(lesson.detail)
                Supporting(lesson.createdAt.localTime())
                FlowRow {
                    TextButton({ model.open(lesson.assignmentId) }, enabled = state.canAct) { Text("Open assignment") }
                    TextButton({ model.planner.change(briefing, BriefingAction.Forget(lesson.id)) }, enabled = state.canAct) {
                        Text("Forget lesson")
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutineCard(
    routine: AssignmentRoutine,
    briefing: ActivityBriefing,
    state: ActivityState,
    model: ActivityViewModel,
) {
    val planner = model.planner
    var expanded by remember(routine.id, routine.version) { mutableStateOf(false) }
    var remove by remember(briefing.revision) { mutableStateOf(false) }
    ActivityCard {
        SectionTitle(routine.title)
        Supporting(routine.summary())
        if (routine.enabled) AdviceButton(state, planner, AdviceSource.Routine(routine.id))
        if (!routine.enabled) Supporting("Disabled. Edit this routine to enable it again.")
        if (routine.version != null) VersionedRoutine(routine, briefing, state, planner)
        if (routine.version == null && routine.enabled) {
            StageButton("Use routine", PlanSource.Routine(routine.id), state, planner, primary = true)
        }
        RoutineDetailsToggle(expanded) { expanded = !expanded }
        if (expanded) {
            RoutineDetails(routine, state, model)
            TextButton({ remove = true }, enabled = state.canAct) { Text("Delete routine", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (remove) {
        ConfirmPlanningAction("Delete routine?", "Remove “${routine.title}” from saved routines.", "Delete", { remove = false }) {
            planner.change(briefing, BriefingAction.DeleteRoutine(routine.id))
        }
    }
}

@Composable
private fun RoutineDetailsToggle(
    expanded: Boolean,
    toggle: () -> Unit,
) {
    TextButton(
        toggle,
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
    ) {
        Text(if (expanded) "Hide details" else "Routine details", Modifier.weight(1f))
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
    }
}

private fun AssignmentRoutine.summary(): String {
    val versionLabel = version?.let { " · Version $it" }.orEmpty()
    val usage = if (uses == 1) "1 use" else "$uses uses"
    val size = if (steps.size == 1) "1 step" else "${steps.size} steps"
    return "$usage · $size$versionLabel"
}

@Composable
internal fun FollowUpActions(
    assignment: Assignment,
    state: ActivityState,
    planner: ActivityPlanner,
) {
    val briefing = state.briefing ?: return
    if (briefing.scope != assignment.item.scope) return
    AdviceButton(state, planner, AdviceSource.Assignment(assignment.item.sourceId))
    var save by remember(assignment.reference, briefing.revision) { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StageButton("Replan", PlanSource.Replan(assignment.reference), state, planner)
        if (assignment.item.status == "completed") {
            TextButton({ save = true }, enabled = state.canAct) { Text("Save as routine") }
        }
    }
    if (save) {
        var title by remember { mutableStateOf(assignment.objective.take(200)) }
        AlertDialog(
            onDismissRequest = { save = false },
            title = { Text("Save as routine") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Supporting("Save a reusable outline in this destination. Each use needs fresh targets and permissions.")
                    OutlinedTextField(title, { title = it }, label = { Text("Routine name") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton({
                    save = false
                    planner.change(briefing, BriefingAction.SaveRoutine(assignment.reference, title.trim()))
                }, enabled = state.canAct && title.trim().length in 1..200) { Text("Save routine") }
            },
            dismissButton = { TextButton({ save = false }) { Text("Cancel") } },
        )
    }
}
