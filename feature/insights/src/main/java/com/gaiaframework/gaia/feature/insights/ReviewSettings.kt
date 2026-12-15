package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import java.time.Instant

internal suspend fun InsightRepository.reviewSettings(
    state: InsightsUiState,
    action: InsightsAction,
): InsightsUiState {
    val revision = state.settings?.preferences?.revision ?: return state
    return try {
        when (action) {
            InsightsAction.Diagnostics -> state.copy(diagnostics = diagnostics())
            InsightsAction.PreviewHistory -> {
                if (state.historyBlocker() != null) return state
                state.copy(history = previewHistory(state.scope, revision))
            }
            is InsightsAction.ImportHistory -> importSelected(state, revision, action.ids)
            else -> state
        }
    } catch (failure: InsightFailure) {
        if (failure.issue != InsightIssue.Unsupported) throw failure
        state.copy(history = null, notice = "This option requires a newer server.")
    }
}

private suspend fun InsightRepository.importSelected(
    state: InsightsUiState,
    revision: Long,
    ids: Set<String>,
): InsightsUiState {
    val history = state.history ?: return state
    val offered = history.items.map { it.id }.toSet()
    if (ids.isEmpty() || !offered.containsAll(ids)) return state
    if (state.historyBlocker() != null || history.expiresAt.instant()?.isAfter(Instant.now()) != true) {
        throw InsightFailure(InsightIssue.Conflict)
    }
    val count = importHistory(state.scope, revision, history.previewId, ids)
    return state.copy(history = null, notice = "Added $count to the inbox. No alerts were sent.")
}
