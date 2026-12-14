package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightScope

interface InsightDiscussion {
    suspend fun preview(
        item: Insight,
        scope: InsightScope,
    ): String

    suspend fun send(
        item: Insight,
        scope: InsightScope,
        message: String,
    ): InsightDiscussionReceipt
}

data class InsightDiscussionReceipt(
    val conversationId: String,
    val runId: String,
)
