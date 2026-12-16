package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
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
    items(briefing.routines, key = { it.id }) { routine -> RoutineCard(routine, briefing, state, model.planner) }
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
    planner: ActivityPlanner,
) {
    var remove by remember(briefing.revision) { mutableStateOf(false) }
    ActivityCard {
        SectionTitle(routine.title)
        Supporting("Uses · ${routine.uses}")
        routine.steps.forEachIndexed { index, step -> Text("${index + 1}. $step") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StageButton("Use routine", PlanSource.Routine(routine.id), state, planner)
            TextButton({ remove = true }, enabled = state.canAct) { Text("Delete routine") }
        }
    }
    if (remove) {
        ConfirmPlanningAction("Delete routine?", "Remove “${routine.title}” from saved routines.", "Delete", { remove = false }) {
            planner.change(briefing, BriefingAction.DeleteRoutine(routine.id))
        }
    }
}

@Composable
internal fun FollowUpActions(
    assignment: Assignment,
    state: ActivityState,
    planner: ActivityPlanner,
) {
    val briefing = state.briefing ?: return
    if (briefing.scope != assignment.item.scope) return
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
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
