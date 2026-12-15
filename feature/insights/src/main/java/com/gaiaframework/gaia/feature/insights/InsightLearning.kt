package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.FeedbackSignal
import com.gaiaframework.gaia.core.model.insights.InsightContinuity
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightSuggestion

internal fun LazyListScope.learningControls(
    state: InsightsUiState,
    current: InsightContinuity,
    dispatch: (InsightsAction) -> Unit,
    save: (ContinuityChange) -> Unit,
) {
    val prefs = state.settings?.preferences ?: return
    val learns = prefs.personalize && (prefs.reliability?.learnBehavior == true || state.canLearnOutcomes)
    if (learns && state.settings.status.reliabilityEnabled && current.suggestions.isNotEmpty()) {
        item {
            SectionTitle("Suggested changes")
            Text("Review how GAIA ranks and delivers updates. Only you can change permissions.")
        }
        items(current.suggestions, key = { "suggestion:${it.id}" }) { suggestion ->
            SuggestedChange(suggestion, !state.busy, dispatch, save)
        }
    }
    feedbackReview(state, current)
    item {
        SectionTitle("Across your account")
        Text("Each switch saves immediately. Source access stays the same.")
        LearningSwitches(prefs, current, !state.busy, save)
        SpokenBriefingSettings(current, state, save)
        TextButton({ dispatch(InsightsAction.Settings) }, enabled = !state.busy) { Text("Manage Insights permissions") }
    }
    item {
        SectionTitle("Feedback · ${state.scopeName}")
        Text("Resetting feedback here leaves other destinations unchanged.")
        if (current.signals.isNotEmpty()) {
            ResetFeedback(null, state, save)
        } else {
            Text("No saved feedback for this destination.", style = MaterialTheme.typography.bodySmall)
        }
    }
    items(current.signals, key = { it.id }) { signal ->
        GaiaCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(signal.kind.titleCase(), style = MaterialTheme.typography.titleSmall)
                Text(signal.feedbackDescription())
                Text("Expires ${signal.expiresAt.readableTime()}", style = MaterialTheme.typography.bodySmall)
                ResetFeedback(signal, state, save)
            }
        }
    }
    item {
        SectionTitle("Recent reflections")
        if (current.reflections.isEmpty()) Text("No reflections to review yet.")
    }
    items(current.reflections) { text ->
        GaiaCard(modifier = Modifier.fillMaxWidth()) { Text(text, Modifier.padding(16.dp)) }
    }
}

private fun LazyListScope.feedbackReview(
    state: InsightsUiState,
    current: InsightContinuity,
) {
    val evaluation = current.evaluation ?: return
    if (state.canLearnOutcomes) item { FeedbackReview(evaluation, state.scopeName) }
}

@Composable
private fun SuggestedChange(
    proposal: InsightSuggestion,
    enabled: Boolean,
    dispatch: (InsightsAction) -> Unit,
    save: (ContinuityChange) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (proposal.question && !proposal.undo) {
                Text("A question from GAIA", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
            Text(proposal.text)
            proposal.evidence?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (proposal.effect == "channels") {
                    Button({ dispatch(InsightsAction.ReviewDelivery) }, enabled = enabled) { Text("Review delivery settings") }
                } else {
                    proposal.applyLabel()?.let {
                        Button({ save(ContinuityChange.Suggestion(proposal.id, true)) }, enabled = enabled) { Text(it) }
                    }
                }
                if (!proposal.undo) {
                    TextButton({ save(ContinuityChange.Suggestion(proposal.id, false)) }, enabled = enabled) { Text("Dismiss") }
                }
            }
        }
    }
}

private fun InsightSuggestion.applyLabel() =
    when (effect) {
        "briefing" -> if (undo) "Restore normal timing" else "Use daily briefing"
        null -> rankingLabel()
        else -> null
    }

private fun InsightSuggestion.rankingLabel() =
    when {
        undo -> "Restore ranking"
        question -> "Accept"
        else -> "Apply suggestion"
    }

private fun FeedbackSignal.feedbackDescription() =
    when (reason) {
        "fewer" -> "Show fewer updates like this."
        "wrong_timing" -> "This update arrived at the wrong time."
        "inaccurate" -> "This update was inaccurate."
        else -> activityDescription() ?: reason.removePrefix("outcome_").outcomeLabel() ?: reason.titleCase()
    }

private fun FeedbackSignal.activityDescription() =
    when (reason) {
        "behavior_snoozed" -> "You snoozed this insight."
        "behavior_dismissed" -> "You dismissed this insight."
        "behavior_resolved_early" -> "You resolved this insight before an alert."
        "behavior_investigated" -> "You investigated this insight within an hour."
        else -> null
    }

@Composable
private fun LearningSwitches(
    prefs: InsightPreferences,
    current: InsightContinuity,
    enabled: Boolean,
    save: (ContinuityChange) -> Unit,
) {
    Toggle(
        "Remember feedback",
        current.rememberFeedback,
        enabled && (prefs.personalize || current.rememberFeedback),
        "Use feedback to adjust future suggestions. Requires Adapt to my feedback.",
    ) { save(ContinuityChange.Settings(rememberFeedback = it)) }
    Toggle(
        "Smart catch-up",
        current.smartCatchUp,
        enabled,
        "Group related updates and holds in Goals and Briefing. Open the original insights to check the evidence.",
    ) { save(ContinuityChange.Settings(smartCatchUp = it)) }
    Toggle(
        "Background investigations",
        current.backgroundInvestigations,
        enabled && (prefs.investigate || current.backgroundInvestigations),
        "Read allowed evidence and GitHub failure details without asking each time. No external changes or conversation search. " +
            "Requires Allow investigations.",
    ) { save(ContinuityChange.Settings(backgroundInvestigations = it)) }
    current.investigationLimit?.let { limit ->
        InvestigationLimit(limit, enabled) { save(ContinuityChange.Settings(investigationLimit = it)) }
    }
    Toggle(
        "Review behavior",
        current.reviewBehavior,
        enabled && (prefs.allowsBehaviorReview || current.reviewBehavior),
        "Prepare periodic reflections on GAIA’s behavior. Requires Adapt to my feedback, Reflect on feedback, " +
            "Identity and learned memory access.",
    ) { save(ContinuityChange.Settings(reviewBehavior = it)) }
}

@Composable
private fun ResetFeedback(
    signal: FeedbackSignal?,
    state: InsightsUiState,
    save: (ContinuityChange) -> Unit,
) {
    var confirm by remember(state.scope, state.continuity?.revision) { mutableStateOf(false) }
    val label = if (signal == null) "Reset all feedback" else "Reset this feedback"
    TextButton({ confirm = true }, enabled = !state.busy) { Text(label) }
    if (confirm) {
        val context = signal?.kind?.titleCase() ?: "All saved feedback"
        ConfirmRemoval("$label?", "$context will be removed from ${state.scopeName}.", !state.busy, { confirm = false }) {
            save(ContinuityChange.Reset(signal?.id))
        }
    }
}

@Composable
internal fun ConfirmRemoval(
    title: String,
    description: String,
    enabled: Boolean,
    close: () -> Unit,
    confirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = { Text(description) },
        confirmButton = {
            TextButton({
                close()
                confirm()
            }, enabled = enabled) { Text(title.removeSuffix("?"), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}
