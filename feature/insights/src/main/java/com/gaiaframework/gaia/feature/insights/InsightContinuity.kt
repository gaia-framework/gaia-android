package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.InsightContinuity
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightGroup
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.LinkDecision

internal val InsightsAction.changesZone: Boolean
    get() = this is InsightsAction.ChangeContinuity && change is ContinuityChange.Settings && change.timeZone != null

internal fun InsightsUiState.canShow(page: InsightReviewPage) =
    when (page) {
        InsightReviewPage.Goals -> collecting && settings?.status?.continuityEnabled == true
        InsightReviewPage.Updates -> collecting && settings?.status?.reviewEnabled == true
        InsightReviewPage.Quiet -> settings?.status?.reviewEnabled == true
    }

internal suspend fun InsightRepository.refreshReview(state: InsightsUiState): InsightsUiState =
    when (state.reviewPage) {
        InsightReviewPage.Updates -> refreshVisit(state)
        InsightReviewPage.Goals -> state.withContinuity(continuity(state.scope))
        else -> state
    }

// Grouped briefings are supplemental. Missing permission must never retain groups from the previous response.
internal suspend fun InsightRepository.briefingGroups(state: InsightsUiState): List<InsightGroup> {
    if (state.feed != InsightFeed.Briefing || !state.canShow(InsightReviewPage.Goals)) return emptyList()
    return try {
        continuity(state.scope).let { if (it.smartCatchUp) it.groups else emptyList() }
    } catch (_: InsightFailure) {
        emptyList()
    }
}

internal suspend fun InsightRepository.applyContinuity(
    state: InsightsUiState,
    action: InsightsAction.ChangeContinuity,
): InsightsUiState {
    if (state.reviewPage != InsightReviewPage.Goals || !state.canShow(InsightReviewPage.Goals)) return state
    if (action.scope != state.scope || action.revision != state.continuity?.revision) throw InsightFailure(InsightIssue.Conflict)
    val change = action.change
    if (change is ContinuityChange.Link && !state.continuity.allows(change)) throw InsightFailure(InsightIssue.Conflict)
    val latest = changeContinuity(state.scope, action.revision, action.change)
    return state.withContinuity(latest).copy(notice = action.change.confirmation(state))
}

internal fun InsightContinuity.allows(change: ContinuityChange.Link): Boolean {
    val situation = situations?.find { it.id == change.id } ?: return false
    val link = situation.links.find { it.itemId == change.itemId } ?: return false
    return change.decision in link.relationship.decisions
}

private fun ContinuityChange.confirmation(state: InsightsUiState): String =
    when (this) {
        is ContinuityChange.Settings -> "Account preference saved."
        is ContinuityChange.Link -> decision.confirmation()
        is ContinuityChange.Suggestion -> suggestionConfirmation(state.continuity)
        is ContinuityChange.SaveGoal -> "Goal saved."
        is ContinuityChange.DeleteGoal -> "Goal deleted."
        is ContinuityChange.Reset -> "Feedback reset for ${state.scopeName}."
    }

private fun LinkDecision.confirmation() =
    when (this) {
        LinkDecision.Confirm -> "Insight linked to this situation."
        LinkDecision.Exclude -> "Link excluded. You can restore it in Manage links."
        LinkDecision.Restore -> "Exclusion removed. GAIA can consider this link again."
    }

private fun ContinuityChange.Suggestion.suggestionConfirmation(continuity: InsightContinuity?): String {
    val suggestion = continuity?.suggestions?.find { it.id == id }
    return when {
        !accept -> "Suggestion dismissed."
        suggestion?.effect == "briefing" ->
            if (suggestion.undo) "Normal timing restored." else "Routine updates will wait for your briefing."
        suggestion?.undo == true -> "Ranking restored."
        else -> "Suggestion applied."
    }
}

private fun InsightsUiState.withContinuity(next: InsightContinuity): InsightsUiState {
    val open =
        detail?.takeIf { item ->
            next.references(item.id)
        }
    val updated = copy(continuity = next, detail = open, preview = preview.takeIf { open != null })
    return updated.copy(planningForm = planningForm?.takeIf { it.validFor(updated) }, planningReview = null)
}

private fun InsightContinuity.references(id: String): Boolean =
    goals.any { id in it.matches } ||
        groups.any { id in it.itemIds } ||
        situations.orEmpty().any { situation -> situation.links.any { it.itemId == id } }

internal val InsightPreferences.allowsBehaviorReview: Boolean
    get() = reflectOnFeedback == true && personalize && "identity" in sources && "learned" in sources
