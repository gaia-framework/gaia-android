package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.features.InsightRepository

internal suspend fun InsightRepository.refreshVisit(state: InsightsUiState): InsightsUiState {
    val updates = catchUp(state.scope)
    val detail = state.detail?.takeIf { open -> updates.items.any { it.id == open.id } }
    return state.copy(updates = updates, detail = detail, preview = state.preview.takeIf { detail != null })
}

internal suspend fun InsightRepository.updateVisit(
    state: InsightsUiState,
    action: InsightsAction,
): InsightsUiState {
    if (action is InsightsAction.ChangeContinuity) return applyContinuity(state, action)
    if (state.settings?.status?.reviewEnabled != true) return state
    return when {
        action is InsightsAction.MarkReviewed && state.reviewPage == InsightReviewPage.Updates -> {
            markReviewed(state, action.checkpoint)
        }
        action is InsightsAction.Simulate && state.reviewPage == InsightReviewPage.Quiet ->
            state.copy(report = quiet(state.scope, action.options), simulation = action.options)
        else -> state
    }
}

private suspend fun InsightRepository.markReviewed(
    state: InsightsUiState,
    checkpoint: String,
): InsightsUiState {
    val snapshot = state.updates ?: return state
    if (checkpoint != snapshot.checkpoint || snapshot.items.isEmpty()) return state
    val count = acknowledge(state.scope, checkpoint)
    val notice = if (count == 1) "1 update reviewed." else "$count updates reviewed."
    return refreshVisit(state.copy(notice = "$notice Your inbox is unchanged."))
}
