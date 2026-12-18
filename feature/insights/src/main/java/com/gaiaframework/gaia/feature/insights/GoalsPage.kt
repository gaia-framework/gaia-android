package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.GoalStep
import com.gaiaframework.gaia.core.model.insights.InsightGoal
import com.gaiaframework.gaia.core.model.insights.InsightGroup
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones

private fun goalSections(hasSituations: Boolean) =
    if (hasSituations) GoalsSection.entries else GoalsSection.entries - GoalsSection.Situations

@Composable
internal fun GoalsPage(
    state: InsightsUiState,
    listState: LazyListState,
    dispatch: (InsightsAction) -> Unit,
    selected: GoalsSection,
    select: (GoalsSection) -> Unit,
) {
    val current = state.continuity ?: return
    val sections = goalSections(current.situations != null)
    val section = selected.takeIf { it in sections } ?: GoalsSection.Goals
    var editor by remember(state.scope, current.revision) { mutableStateOf<ContinuityChange.SaveGoal?>(null) }
    // The keyboard can remove the working hours row from the visible list mid-edit.
    var editingHours by remember(state.scope, current.revision, state.zoneName) { mutableStateOf(false) }
    val save: (ContinuityChange) -> Unit = {
        dispatch(InsightsAction.ChangeContinuity(state.scope, current.revision, it))
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sections.forEach { tab ->
                    FilterChip(section == tab, { select(tab) }, { Text(tab.label) })
                }
            }
            Text("Destination · ${state.scopeName}", style = MaterialTheme.typography.labelLarge)
            TimeWindowAction(state, section, dispatch)
        }
        when (section) {
            GoalsSection.Learning -> learningControls(state, current, dispatch, save)
            GoalsSection.Situations -> situationList(state, dispatch, save) { select(GoalsSection.Goals) }
            GoalsSection.Goals -> goalList(state, dispatch, save, { editingHours = true }) { editor = it }
        }
    }
    if (editingHours) {
        HoursEditor(state, { editingHours = false }) {
            editingHours = false
            save(it)
        }
    }
    editor?.let { draft ->
        GoalEditor(draft, state, { editor = null }) {
            editor = null
            save(it)
        }
    }
}

private fun LazyListScope.goalList(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
    save: (ContinuityChange) -> Unit,
    editHours: () -> Unit,
    edit: (ContinuityChange.SaveGoal) -> Unit,
) {
    val current = state.continuity ?: return
    if (current.smartCatchUp) catchUpGroups(current.groups, state, dispatch)
    item {
        SectionTitle("Goals · ${current.goals.size} of 12")
        if (current.goals.size >= 12) {
            Text("This destination has reached the goal limit. Delete an existing goal to add another.")
        } else {
            Text("Track milestones in this destination. Check off your own steps or let GAIA verify release progress.")
        }
    }
    if (current.workSchedule != null) item { WorkScheduleSettings(state, editHours) }
    item {
        Button(
            {
                edit(
                    ContinuityChange.SaveGoal(null, "", "active", listOf(GoalStep("")), includePlanning = current.supportsGoalPlanning),
                )
            },
            enabled = !state.busy && current.goals.size < 12,
        ) { Text("Add goal") }
    }
    items(current.goals, key = { it.id }) { goal ->
        GoalCard(goal, state, dispatch, save, edit)
    }
}

internal fun LazyListScope.catchUpGroups(
    groups: List<InsightGroup>,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    if (groups.isEmpty()) return
    item { SectionTitle("Catch up at a glance") }
    items(groups.sortedByDescending { it.urgent }) { group ->
        GaiaCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (group.urgent) Text("Urgent", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                Text(group.title, style = MaterialTheme.typography.titleMedium)
                Text(group.summary)
                InsightLinks(group.itemIds, group.title, state, dispatch)
            }
        }
    }
}

@Composable
private fun InsightLinks(
    ids: List<String>,
    context: String,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    if (ids.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ids.forEachIndexed { index, id ->
            val title = state.items.find { it.id == id }?.title
            val label = title ?: if (ids.size == 1) "Review insight" else "Review insight ${index + 1}"
            OutlinedButton(
                { dispatch(InsightsAction.Open(id)) },
                Modifier.semantics { contentDescription = "$label for $context" },
                enabled = !state.busy && id != state.detail?.id,
            ) { Text(label) }
        }
    }
}

@Composable
private fun GoalCard(
    goal: InsightGoal,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
    save: (ContinuityChange) -> Unit,
    edit: (ContinuityChange.SaveGoal) -> Unit,
) {
    val draft =
        ContinuityChange.SaveGoal(
            goal.id,
            goal.title,
            goal.state,
            goal.steps,
            goal.targetAt,
            includePlanning = state.continuity?.supportsGoalPlanning == true,
        )
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(goal.title)
            goal.targetAt?.let {
                val zone = InsightTimeZones.resolve(state.zoneName)
                val target = if (zone == null) it else it.instant()?.inZone(zone) ?: "Unknown time"
                Text("Target · $target${zone?.let { tz -> " ($tz)" }.orEmpty()}", style = MaterialTheme.typography.bodyMedium)
            }
            GoalProgress(goal, state)
            ExploreGoal(state, goal.id, dispatch)
            goal.steps.forEachIndexed { index, step ->
                Milestone(step, !state.busy && goal.state != "completed", goal.automaticChecksStopped) { done ->
                    save(draft.copy(steps = goal.steps.mapIndexed { i, old -> if (index == i) old.copy(done = done) else old }))
                }
            }
            InsightLinks(goal.matches, goal.title, state, dispatch)
            GoalActions(draft, !state.busy, save) { edit(draft) }
            DelegateGoal(goal, state)
        }
    }
}

internal val InsightGoal.automaticChecksStopped get() = state != "active" && steps.any { it.automatic }

internal const val TRACKING_REQUIREMENTS =
    "In Insights settings, choose Dependency under Topics. For GitHub checks, select each repository under Sources. " +
        "Turn on Background investigations in Learning & feedback."

@Composable
private fun GoalProgress(
    goal: InsightGoal,
    state: InsightsUiState,
) {
    val labelStyle = MaterialTheme.typography.labelLarge
    if (goal.automaticChecksStopped) {
        Text("${goal.state.titleCase()} · Automatic checks stopped", style = labelStyle)
        return
    }
    val count = goal.steps.count { it.done }
    Text("${goal.state.titleCase()} · $count of ${goal.steps.size} milestones done", style = labelStyle)
    LinearProgressIndicator(progress = { count.toFloat() / goal.steps.size.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
    val topics =
        state.settings
            ?.preferences
            ?.categories
            .orEmpty()
    val checksEnabled = state.continuity?.backgroundInvestigations == true && "dependency" in topics
    if (!checksEnabled && goal.steps.any { it.automatic }) {
        Text(TRACKING_REQUIREMENTS, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Milestone(
    step: GoalStep,
    enabled: Boolean,
    checksStopped: Boolean,
    check: (Boolean) -> Unit,
) {
    if (step.automatic && checksStopped) {
        Text(step.label, style = MaterialTheme.typography.bodyMedium)
        return
    }
    val manual = enabled && !step.automatic
    Row(
        Modifier.fillMaxWidth().toggleable(step.done, manual, Role.Checkbox, onValueChange = check).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(step.done, null, enabled = manual)
        Column {
            Text(step.label)
            step.minutes?.let { Text("$it min", style = MaterialTheme.typography.bodySmall) }
            if (step.automatic) {
                Text("Automatic check", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                if (step.detail.isNotBlank()) Text(step.detail, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun GoalActions(
    draft: ContinuityChange.SaveGoal,
    enabled: Boolean,
    save: (ContinuityChange) -> Unit,
    edit: () -> Unit,
) {
    var deleting by remember(draft) { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(edit, enabled = enabled) { Text("Edit goal") }
        if (draft.state == "active") {
            TextButton({ save(draft.copy(state = "paused")) }, enabled = enabled) { Text("Pause") }
        } else {
            TextButton({ save(draft.copy(state = "active")) }, enabled = enabled) {
                Text(if (draft.state == "paused") "Resume" else "Reopen")
            }
        }
        if (draft.state != "completed") {
            TextButton({ save(draft.copy(state = "completed")) }, enabled = enabled) { Text("Complete") }
        }
        TextButton({ deleting = true }, enabled = enabled) { Text("Delete", color = MaterialTheme.colorScheme.error) }
    }
    if (deleting) {
        ConfirmRemoval("Delete goal?", "Remove “${draft.title}” and its milestones from this destination?", enabled, {
            deleting = false
        }) { save(ContinuityChange.DeleteGoal(requireNotNull(draft.id))) }
    }
}
