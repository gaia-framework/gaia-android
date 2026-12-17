package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.AssignmentReference
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.PlanRecommendation
import com.gaiaframework.gaia.core.model.activity.PlanSource
import com.gaiaframework.gaia.core.model.activity.PlanningOptions

internal fun LazyListScope.planningOptions(
    briefing: ActivityBriefing,
    state: ActivityState,
    planner: ActivityPlanner,
) {
    val options = briefing.planning ?: return item { Supporting("Planning is unavailable here.") }
    item {
        ActivityCard {
            SectionTitle("Suggestions for this destination")
            Supporting("You review each draft before GAIA can start work.")
            Options(options, briefing.learning, state, planner) { planner.change(briefing, BriefingAction.Planning(it)) }
        }
    }
    briefing.reliability?.let { counts ->
        item {
            ActivityCard {
                SectionTitle("Outcome evidence")
                Supporting("Based on available records for this destination.")
                OutcomeCount("Independently verified", counts.verified)
                OutcomeCount("Confirmed by you", counts.confirmed)
                OutcomeCount("Uncertain", counts.uncertain)
                OutcomeCount("Failed", counts.failed)
                OutcomeCount("Corrected", counts.corrected)
                OutcomeCount("Reversed", counts.reversed)
            }
        }
    }
}

@Composable
private fun OutcomeCount(
    label: String,
    value: Int,
) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f))
        Text(value.toString(), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Options(
    options: PlanningOptions,
    learning: Boolean,
    state: ActivityState,
    planner: ActivityPlanner,
    save: (PlanningOptions) -> Unit,
) {
    val pending = state.editor.preferences
    if (pending != null && pending.initial != options) {
        Supporting("These preferences changed elsewhere. Check the latest settings before editing.")
        TextButton({ planner.edit(PlanEditor()) }, enabled = state.canAct) { Text("Load latest settings") }
        return
    }
    val enabled = state.canAct
    val value = pending?.value ?: options

    fun edit(next: PlanningOptions) = planner.edit(PlanEditor(preferences = PreferenceChanges(options, next)))
    Choice("Suggest plans", value.suggestPlans, enabled) { edit(value.copy(suggestPlans = it)) }
    Choice("Suggest reusable routines", value.suggestRoutines, enabled) { edit(value.copy(suggestRoutines = it)) }
    if (value.suggestRoutines && !learning) {
        Supporting("Turn on learning in Routines & learning to receive suggestions.")
    }
    HorizontalDivider()
    ReplanOptions(value, enabled, ::edit)
    Button({ save(value) }, enabled = enabled && value != options, modifier = Modifier.fillMaxWidth()) { Text("Save preferences") }
}

@Composable
private fun ReplanOptions(
    value: PlanningOptions,
    enabled: Boolean,
    edit: (PlanningOptions) -> Unit,
) {
    Choice("Suggest revised plans", value.autoReplan, enabled && value.limit > 0) {
        edit(value.copy(autoReplan = it, maxReplans = if (it) value.maxReplans.coerceAtLeast(1) else value.maxReplans))
    }
    ReplanLimit(value, enabled, edit)
    if (value.limit == 0) Supporting("This server has disabled suggestions for revised plans.")
}

@Composable
private fun ReplanLimit(
    value: PlanningOptions,
    enabled: Boolean,
    edit: (PlanningOptions) -> Unit,
) {
    if (value.autoReplan) {
        Supporting("If a step is blocked, GAIA can suggest alternatives for you to review.")
        Text("Suggestions per issue · ${value.maxReplans} of ${value.limit}", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                { edit(value.copy(maxReplans = value.maxReplans - 1)) },
                enabled = enabled && value.maxReplans > 0,
                modifier = Modifier.weight(1f),
            ) { Text("Fewer") }
            OutlinedButton(
                { edit(value.copy(maxReplans = value.maxReplans + 1)) },
                enabled = enabled && value.maxReplans < value.limit,
                modifier = Modifier.weight(1f),
            ) { Text("More") }
        }
        if (value.maxReplans == 0) Supporting("Zero pauses suggestions for revised plans.")
    }
}

@Composable
internal fun Choice(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled, Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun Recommendation(
    recommendation: PlanRecommendation,
    state: ActivityState,
    planner: ActivityPlanner,
) {
    HorizontalDivider()
    SectionTitle(recommendation.title)
    Supporting(recommendation.reason)
    val ref = AssignmentReference(recommendation.assignmentId, recommendation.assignmentRevision)
    StageButton("Review revised plan", PlanSource.Replan(ref), state, planner)
}

@Composable
internal fun LinkedInsight(
    briefing: ActivityBriefing,
    editor: PlanEditor,
    enabled: Boolean,
    edit: (PlanEditor) -> Unit,
) {
    val options = briefing.linkableGoals
    val selected = editor.insightGoalId
    if (options.isEmpty() && selected == null) return
    var open by remember(briefing.scope) { mutableStateOf(false) }
    val title = options.firstOrNull { it.id == selected }?.title
    FlowRow {
        OutlinedButton({ open = true }, enabled = enabled && options.isNotEmpty()) {
            Text(title?.let { "Insights goal · $it" } ?: "Link an Insights goal")
        }
        if (selected != null) {
            TextButton({ edit(editor.copy(insightGoalId = null)) }, enabled = enabled) { Text("Clear link") }
        }
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Link an Insights goal") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Supporting("Active goals in this destination. Linking does not complete milestones.")
                options.forEach { goal ->
                    TextButton({
                        open = false
                        edit(editor.copy(insightGoalId = goal.id))
                    }, enabled = enabled) { Text(goal.title) }
                }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text("Cancel") } },
    )
}
