package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.AdviceSource
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.GuidedPlan
import com.gaiaframework.gaia.core.model.activity.PlanSource

@Composable
internal fun PlanningScreen(
    state: ActivityState,
    model: ActivityViewModel,
    navigate: (String) -> Unit,
) {
    val panel = state.panel ?: return
    val briefing = state.briefing
    if (briefing == null) {
        TextButton({ model.refresh() }, enabled = !state.busy) { Text("Reload briefing") }
        return
    }
    val discard = planningDiscardAction(state, model.planner)
    val scroll = rememberLazyListState()
    LaunchedEffect(panel, briefing.plan?.id) { scroll.scrollToItem(0) }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = scroll,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Supporting(state.destinations.description(briefing.scope)) }
        when (panel) {
            PlanningPanel.Plan, PlanningPanel.NewObjective -> editor(briefing, state, model.planner, panel, discard)
            PlanningPanel.Objectives -> objectives(briefing, state, model)
            PlanningPanel.Routines -> routines(briefing, state, model)
            PlanningPanel.EditRoutine, PlanningPanel.UseRoutine -> routineForm(briefing, state, model.planner)
            PlanningPanel.Options -> planningOptions(briefing, state, model.planner)
            PlanningPanel.Alerts ->
                item {
                    ActivityCard {
                        AlertOptions(briefing, state.canAct, model.planner)
                        TextButton({ navigate(briefing.scope.activityInsightRoute()) }) { Text("Insight settings") }
                    }
                }
        }
    }
}

private fun PlanEditor.canReviewOutcomes(
    ongoing: Boolean,
    error: String?,
) = !ongoing && error == null && steps.isNotEmpty()

private fun LazyListScope.editor(
    briefing: ActivityBriefing,
    state: ActivityState,
    planner: ActivityPlanner,
    panel: PlanningPanel,
    discard: () -> Unit,
) {
    if (state.planConflict) {
        item { ChangedDraft(state, planner) }
        return
    }
    val ongoing = panel == PlanningPanel.NewObjective
    val plan = briefing.plan.takeUnless { ongoing }
    val value = state.editor
    val invalid = value.invalid(panel, state.capabilities?.maxSteps ?: 16)
    item { EditorIntroduction(ongoing, plan) }
    draftFields(state, planner, ongoing, plan, invalid)
    if (ongoing) {
        item { TargetDate(value, state.canEditPlan, planner::edit) }
        item { LinkedInsight(briefing, value, state.canEditPlan, planner::edit) }
    }
    if (plan != null) item { StepDependencies(value, state.canEditPlan, planner::edit) }
    if (value.canReviewOutcomes(ongoing, invalid)) {
        item { AdviceButton(state, planner, AdviceSource.Draft(value.steps)) }
    }
    item {
        EditorActions(briefing, state, planner, ongoing, invalid == null)
        if (plan != null) TextButton(discard, enabled = state.canAct) { Text("Discard draft") }
    }
}

private fun LazyListScope.draftFields(
    state: ActivityState,
    planner: ActivityPlanner,
    ongoing: Boolean,
    plan: GuidedPlan?,
    invalid: String?,
) {
    val value = state.editor
    item {
        OutlinedTextField(
            value = value.title,
            onValueChange = { planner.edit(value.copy(title = it)) },
            label = { Text(if (plan == null) "Objective" else "Plan title") },
            enabled = state.canEditPlan,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    item {
        OutlinedTextField(
            value = value.lines,
            onValueChange = { planner.edit(value.copy(lines = it)) },
            label = { Text(if (ongoing) "Milestones" else "Steps") },
            placeholder = { Text("One per line") },
            minLines = 3,
            enabled = state.canEditPlan,
            modifier = Modifier.fillMaxWidth(),
            isError = invalid != null,
            supportingText = { Text(invalid ?: "One per line. Plain text needs your confirmation.") },
        )
    }
}

@Composable
private fun EditorIntroduction(
    ongoing: Boolean,
    plan: GuidedPlan?,
) {
    when {
        ongoing -> Supporting("Keep milestones across assignments. A target date helps track progress without starting work.")
        plan != null -> DraftSummary(plan)
        else -> Supporting("Describe an outcome. Steps are optional. GAIA will suggest a draft you can edit before review.")
    }
}

@Composable
private fun DraftSummary(plan: GuidedPlan) {
    ActivityCard {
        SectionTitle("Staged plan · ${plan.permission.title}")
        plan.changeLimit?.let { Supporting("Original change limit · $it") }
        plan.explanation.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (plan.preserved.isNotEmpty()) {
            SectionTitle("Evidence kept")
            plan.preserved.forEach { Supporting(it.localEvidence()) }
        }
        if (plan.removed.isNotEmpty()) {
            SectionTitle("Steps left out")
            plan.removed.forEach { Supporting(it) }
        }
        Supporting("Review the final steps, permissions and change limit on the proposal before starting.")
    }
}

internal fun String.localEvidence(): String {
    val timestamp = substringAfterLast(" · ", "")
    if (!timestamp.endsWith("Z")) return this
    return removeSuffix(timestamp) + timestamp.localTime(fallback = timestamp)
}

@Composable
private fun EditorActions(
    briefing: ActivityBriefing,
    state: ActivityState,
    planner: ActivityPlanner,
    ongoing: Boolean,
    valid: Boolean,
) {
    val value = state.editor
    val focus = LocalFocusManager.current
    val plan = briefing.plan.takeUnless { ongoing }
    val (label, change) = value.submit(ongoing, plan)
    if (plan?.sourceChanged(state.assignment?.reference) == true) {
        Supporting("The original assignment changed. Copy any edits you need and return to the assignment to review its latest status.")
        return
    }
    if (!briefing.hasGoal(value.insightGoalId)) {
        Supporting("That Insights goal is unavailable. Clear the link or choose another goal.")
        return
    }
    val complete = value.title.isNotBlank() && valid && (change is BriefingAction.Plan || value.steps.isNotEmpty())
    Button(
        onClick = {
            focus.clearFocus()
            planner.change(briefing, change)
        },
        enabled = state.canAct && complete && (ongoing || state.canDelegate),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(label) }
}

private fun ActivityBriefing.hasGoal(selected: String?) = selected == null || linkableGoals.any { it.id == selected }

private fun PlanEditor.submit(
    ongoing: Boolean,
    plan: GuidedPlan?,
) = when {
    ongoing -> "Add objective" to BriefingAction.Objective(title.trim(), steps, targetAt, insightGoalId)
    plan != null -> "Create proposal for review" to BriefingAction.Propose(plan.id, title.trim(), steps)
    else -> "Generate draft" to BriefingAction.Plan(PlanSource.Text(title.trim(), steps))
}

@Composable
internal fun StageButton(
    label: String,
    source: PlanSource,
    state: ActivityState,
    planner: ActivityPlanner,
    primary: Boolean = false,
) {
    val briefing = state.briefing ?: return
    if (!state.canDelegate) return
    val draft = state.editor.routine
    val enabled = state.canAct && draft?.errors.isNullOrEmpty()
    var confirm by remember(briefing.revision, source) { mutableStateOf(false) }

    fun stage() = planner.change(briefing, BriefingAction.Plan(source))

    fun requestStage() {
        if (briefing.plan == null) stage() else confirm = true
    }
    if (primary) {
        Button(::requestStage, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(label) }
    } else {
        OutlinedButton(::requestStage, enabled = enabled) { Text(label) }
    }
    if (confirm) {
        ConfirmPlanningAction(
            "Replace the staged plan?",
            "Replace “${briefing.plan?.title}” with a new draft. Existing assignments stay unchanged.",
            "Replace draft",
            { confirm = false },
            ::stage,
        )
    }
}
