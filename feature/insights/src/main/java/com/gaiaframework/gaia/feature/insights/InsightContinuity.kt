package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.InsightContinuity
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightGroup
import com.gaiaframework.gaia.core.model.insights.InsightPreferences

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
    val latest = changeContinuity(state.scope, action.revision, action.change)
    val notice =
        when (action.change) {
            is ContinuityChange.Settings -> "Account preference saved."
            is ContinuityChange.SaveGoal -> "Goal saved."
            is ContinuityChange.DeleteGoal -> "Goal deleted."
            is ContinuityChange.Reset -> "Feedback reset for ${state.scopeName}."
        }
    return state.withContinuity(latest).copy(notice = notice)
}

private fun InsightsUiState.withContinuity(next: InsightContinuity): InsightsUiState {
    val open =
        detail?.takeIf { item ->
            next.goals.any { item.id in it.matches } || next.groups.any { item.id in it.itemIds }
        }
    return copy(continuity = next, detail = open, preview = preview.takeIf { open != null })
}

internal val InsightPreferences.allowsBehaviorReview: Boolean
    get() = reflectOnFeedback == true && personalize && "identity" in sources && "learned" in sources
