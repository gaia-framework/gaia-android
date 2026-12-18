package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.AdviceSource
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.OutcomeAdvice

internal data class AdviceReview(
    val source: AdviceSource,
    val result: OutcomeAdvice?,
    val example: Assignment? = null,
    val evidenceUnavailable: Boolean = false,
)

internal fun ActivityState.canAsk(source: AdviceSource): Boolean {
    val snapshot = briefing ?: return false
    if (!canAct || !snapshot.offersAdvice || planConflict) return false
    return when (source) {
        is AdviceSource.Assignment -> matchesAssignment(snapshot, source)
        is AdviceSource.Routine -> snapshot.routines.any { it.id == source.id && it.enabled }
        is AdviceSource.Draft -> currentDraft(source, snapshot)
    }
}

private fun ActivityState.matchesAssignment(
    snapshot: ActivityBriefing,
    source: AdviceSource.Assignment,
): Boolean {
    val item = assignment?.item ?: return false
    return item.scope == snapshot.scope && item.sourceId == source.id
}

private val ActivityBriefing.offersAdvice get() = contextualAdvice && learning

private fun ActivityState.currentDraft(
    source: AdviceSource.Draft,
    snapshot: ActivityBriefing,
): Boolean {
    if (panel != PlanningPanel.Plan || source.steps.isEmpty()) return false
    return editor.planId == snapshot.plan?.id &&
        editor.steps == source.steps &&
        snapshot.plan?.sourceChanged(assignment?.reference) != true
}

internal fun ActivityState.permitsChange(
    action: BriefingAction,
    snapshot: ActivityBriefing,
): Boolean {
    if (!canAct || briefing != snapshot || planConflict) return false
    return when (action) {
        BriefingAction.Seen -> snapshot.partial.isEmpty()
        is BriefingAction.DismissAdvice -> advice?.result?.id == action.id
        is BriefingAction.Propose -> snapshot.plan?.sourceChanged(assignment?.reference) != true
        else -> true
    }
}

internal fun ActivityState.afterPreferenceChange(action: BriefingAction) =
    when (action) {
        is BriefingAction.Settings -> copy(notice = "Preferences updated.")
        is BriefingAction.DismissAdvice -> copy(notice = "Advice dismissed.", advice = null)
        BriefingAction.Seen -> copy(notice = "Briefing reviewed. Unresolved decisions will stay visible.")
        else -> copy(editor = PlanEditor(), notice = "Changes saved.")
    }

internal fun ActivityState.withSuggestedCheck(): PlanEditor? {
    val source = advice?.source as? AdviceSource.Draft ?: return null
    val line = advice.result?.check ?: return null
    if (!canAsk(source) || !line.matchesDraft(source.steps)) return null
    val next = editor.copy(lines = (editor.steps + line).joinToString("\n"))
    return next.takeIf { it.invalid(PlanningPanel.Plan, capabilities?.maxSteps ?: 16) == null }
}

@Composable
internal fun AdviceButton(
    state: ActivityState,
    planner: ActivityPlanner,
    source: AdviceSource,
) {
    val briefing = state.briefing ?: return
    if (!briefing.offersAdvice) return
    val advice = state.advice?.takeIf { it.source == source && state.canAsk(source) }
    if (advice == null) {
        OutlinedButton({ planner.askForAdvice(state, source) }, enabled = state.canAsk(source)) { Text("Check past outcomes") }
        return
    }
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val result = advice.result
        if (result == null) {
            Supporting("No comparable outcomes support a recommendation yet.")
        } else {
            SectionTitle(result.title)
            Text(result.detail)
            Evidence(result, advice) { planner.askForAdvice(state, source, it) }
            if (state.withSuggestedCheck() != null) {
                Supporting("Suggested check · " + result.check)
                OutlinedButton({ planner.addCheck(state) }) { Text("Add check to draft") }
            }
            TextButton({ planner.change(briefing, BriefingAction.DismissAdvice(result.id)) }) { Text("Dismiss") }
        }
    }
}

@Composable
private fun Evidence(
    advice: OutcomeAdvice,
    review: AdviceReview,
    open: (String) -> Unit,
) {
    if (advice.examples.isEmpty()) return
    var expanded by remember(advice.id) { mutableStateOf(review.example != null || review.evidenceUnavailable) }
    TextButton({ expanded = !expanded }) { Text(if (expanded) "Hide evidence" else "Review evidence") }
    if (!expanded) return
    if (review.evidenceUnavailable) Supporting("That example is no longer available.")
    advice.examples.distinctBy { it.assignmentId }.forEach { item ->
        TextButton({ open(item.assignmentId) }) { Text(item.title) }
        review.example?.takeIf { it.item.sourceId == item.assignmentId }?.let { ExampleDetails(it) }
    }
}

@Composable
private fun ExampleDetails(example: Assignment) {
    ActivityCard {
        Supporting(example.item.status.label() + " \u00b7 " + example.item.updatedAt.localTime())
        Text(example.result?.takeIf { it.isNotBlank() } ?: example.item.detail)
        example.steps.forEach { step ->
            StepTitle(step)
            if (step.detail.isNotBlank()) Text(step.detail)
            step.verifiedAt?.let { Supporting(it.localTime()) }
        }
    }
}
