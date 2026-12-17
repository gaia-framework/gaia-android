package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.ObjectiveAction
import com.gaiaframework.gaia.core.model.activity.OngoingObjective
import com.gaiaframework.gaia.core.model.activity.PlanSource
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun LazyListScope.objectives(
    briefing: ActivityBriefing,
    state: ActivityState,
    model: ActivityViewModel,
) {
    item {
        Supporting("Track milestones over time and plan one assignment at a time.")
        Button({ model.planner.open(PlanningPanel.NewObjective) }, enabled = state.canAct) { Text("New objective") }
    }
    items(briefing.goals, key = { it.id }) { goal ->
        ActivityCard {
            SectionTitle(goal.title)
            Supporting("${goal.status.label()} · ${goal.completed} of ${goal.milestones.size} milestones")
            goal.targetAt?.let { Supporting("Target · ${it.localTime()}") }
            briefing.linkableGoals.firstOrNull { it.id == goal.insightGoalId }?.let { Supporting("Insights goal · ${it.title}") }
            goal.next?.let { Text("Next · $it") }
            ObjectiveActions(goal, briefing, state, model.planner)
            GoalProgress(goal, state.canAct, model::open)
        }
    }
}

@Composable
private fun GoalProgress(
    goal: OngoingObjective,
    enabled: Boolean,
    open: (String) -> Unit,
) {
    var expanded by remember(goal.id) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) { Text(if (expanded) "Hide progress" else "Milestones & assignments") }
    if (!expanded) return
    goal.milestones.forEachIndexed { index, milestone ->
        val label = if (index < goal.completed) "Done" else "Remaining"
        Supporting("${index + 1}. $milestone · $label")
    }
    goal.assignmentIds.forEachIndexed { index, id ->
        TextButton({ open(id) }, enabled = enabled) { Text("Open assignment ${index + 1}") }
    }
}

@Composable
private fun ObjectiveActions(
    goal: OngoingObjective,
    briefing: ActivityBriefing,
    state: ActivityState,
    planner: ActivityPlanner,
) {
    var decision by remember(briefing.revision, goal) { mutableStateOf<ObjectiveAction?>(null) }

    fun send(operation: ObjectiveAction) = planner.change(briefing, BriefingAction.UpdateObjective(goal.id, operation))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (goal.status == "active") {
            StageButton("Plan next steps", PlanSource.Goal(goal.id), state, planner)
            OutlinedButton(
                { decision = ObjectiveAction.Advance },
                enabled = state.canAct && goal.next != null,
            ) { Text("Confirm milestone") }
            TextButton({ send(ObjectiveAction.Pause) }, enabled = state.canAct) { Text("Pause") }
        }
        if (goal.status == "paused") {
            TextButton({ send(ObjectiveAction.Resume) }, enabled = state.canAct) { Text("Resume") }
        }
        if (goal.status == "active") {
            TextButton({ decision = ObjectiveAction.Finish }, enabled = state.canAct) { Text("Finish") }
        }
        TextButton({ decision = ObjectiveAction.Delete }, enabled = state.canAct) { Text("Delete") }
    }
    decision?.let { operation ->
        val subject = if (operation == ObjectiveAction.Advance) goal.next else goal.title
        val label = if (operation == ObjectiveAction.Advance) "Mark milestone done" else "${operation.name} objective"
        ConfirmPlanningAction("$label?", "“$subject”\nThis leaves linked assignments unchanged.", label, { decision = null }) {
            send(operation)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TargetDate(
    editor: PlanEditor,
    enabled: Boolean,
    edit: (PlanEditor) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val date = editor.target?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    FlowRow {
        OutlinedButton({ open = true }, enabled = enabled) { Text(date?.let { "Target · $it" } ?: "Set target date") }
        if (date != null) TextButton({ edit(editor.copy(target = null)) }, enabled = enabled) { Text("Clear date") }
    }
    if (!open) return
    val picker =
        rememberDatePickerState(
            editor.target
                ?.atStartOfDay(ZoneOffset.UTC)
                ?.toInstant()
                ?.toEpochMilli(),
        )
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton({
                open = false
                picker.selectedDateMillis?.let {
                    edit(editor.copy(target = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()))
                }
            }, enabled = enabled && picker.selectedDateMillis != null) { Text("Set date") }
        },
        dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
    ) { DatePicker(picker) }
}
