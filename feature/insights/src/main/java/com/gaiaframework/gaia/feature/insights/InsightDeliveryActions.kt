package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.allowsAlertScope
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightDelivery
import com.gaiaframework.gaia.core.model.insights.InsightResponse
import com.gaiaframework.gaia.core.model.insights.InsightScope
import java.time.Instant

internal fun InsightsUiState.canOpenProjectAlert(item: Insight): Boolean {
    val project = item.projectId ?: return false
    if (scope != InsightScope() || reviewPage != null || items.isNotEmpty()) return false
    val account = settings ?: return false
    return item.allowsAlertScope(account.status, account.preferences) &&
        account.sources.any { it.id == "project:$project" && it.kind == "project" }
}

internal val InsightsUiState.canLearnOutcomes: Boolean
    get() {
        val account = settings ?: return false
        val prefs = account.preferences
        return account.status.reliabilityEnabled && prefs.personalize && prefs.reliability?.learnOutcomes == true
    }

internal fun InsightsUiState.canRespond(item: Insight) =
    collecting &&
        settings?.status?.reliabilityEnabled == true &&
        item.state == "active" &&
        item.expiresAt.instant()?.isAfter(Instant.now()) == true

internal suspend fun InsightRepository.changeDelivery(
    state: InsightsUiState,
    action: InsightsAction.ChangeDelivery,
): InsightsUiState {
    val item = state.detail ?: return state
    val delivery = item.delivery ?: return state
    if (item.id != action.id || item.revision != action.revision || !item.inScope(state.scope)) {
        throw InsightFailure(InsightIssue.Conflict)
    }
    if (!state.canRespond(item) || !delivery.supports(action.response, state.canLearnOutcomes)) return state
    val updated = respond(item, action.response)
    return state.copy(
        detail = updated,
        items = state.items.map { if (it.id == item.id) updated else it },
        preview = null,
        notice = action.response.confirmation(),
    )
}

private fun InsightDelivery.supports(
    action: InsightResponse,
    canLearn: Boolean,
) = when (action) {
    InsightResponse.Received -> false
    InsightResponse.Acknowledge -> !acknowledged
    InsightResponse.Protect -> !protected && canProtect
    InsightResponse.Unprotect -> protected
    else -> canLearn && action.feedback
}

private fun InsightResponse.confirmation() =
    when (this) {
        InsightResponse.Acknowledge -> "Acknowledged. This insight stays in your inbox."
        InsightResponse.Protect -> "Deadline protection enabled."
        InsightResponse.Unprotect -> "Deadline protection removed."
        InsightResponse.ClearOutcome -> "Feedback removed."
        else -> "Feedback saved."
    }
