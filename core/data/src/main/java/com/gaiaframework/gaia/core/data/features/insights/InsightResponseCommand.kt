package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightResponse
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun Insight.responseCommand(
    action: InsightResponse,
    notificationId: String?,
) = buildJsonObject {
    if ((action == InsightResponse.Received) != (notificationId != null)) throw InsightFailure(InsightIssue.Rejected)
    put("revision", revision)
    put("action", action.key)
    notificationId?.let { put("notificationId", it) }
}
