package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.activity.BriefingAction

@Composable
internal fun planningBackAction(
    state: ActivityState,
    model: ActivityViewModel,
): () -> Unit {
    var confirm by remember(state.panel, state.editor) { mutableStateOf(false) }
    if (confirm) {
        ConfirmPlanningAction(
            "Discard unsaved edits?",
            "Leaving this screen will remove your local edits. Saved work stays unchanged.",
            "Discard edits",
            { confirm = false },
            model::back,
        )
    }
    return { if (model.state.value.hasUnsavedEdits) confirm = true else model.back() }
}

@Composable
internal fun planningDiscardAction(
    state: ActivityState,
    planner: ActivityPlanner,
): () -> Unit {
    val briefing = state.briefing
    val plan = briefing?.plan
    var confirm by remember(state.panel, plan?.id) { mutableStateOf(false) }
    if (confirm && plan != null) {
        ConfirmPlanningAction(
            "Discard staged draft?",
            "This removes the draft across your devices, including any unsaved edits. Existing assignments stay unchanged.",
            "Discard",
            { confirm = false },
        ) { planner.change(briefing, BriefingAction.Discard(plan.id)) }
    }
    return { confirm = true }
}

@Composable
internal fun ChangedDraft(
    state: ActivityState,
    planner: ActivityPlanner,
) {
    val latest = state.briefing?.plan
    var confirm by remember(latest?.id) { mutableStateOf(false) }
    ActivityCard {
        SectionTitle("Unsaved edits")
        Supporting("The staged plan changed. Your edits are still here. Select any text you want to keep.")
        SelectionContainer { Text(listOf(state.editor.title, state.editor.lines).joinToString("\n")) }
        if (latest == null) {
            OutlinedButton({
                planner.open(PlanningPanel.Plan)
                planner.edit(state.editor.copy(planId = null))
            }, enabled = state.canAct) { Text("Continue as a new draft") }
        } else {
            SectionTitle("Latest draft")
            Text(latest.title)
            latest.steps.forEachIndexed { index, step -> Supporting("${index + 1}. $step") }
            OutlinedButton({ confirm = true }, enabled = state.canAct) { Text("Review latest draft") }
        }
    }
    if (confirm) {
        ConfirmPlanningAction(
            "Discard unsaved edits?",
            "Open the latest staged plan and discard your local edits. No work will start.",
            "Discard edits",
            { confirm = false },
        ) { planner.open(PlanningPanel.Plan) }
    }
}
