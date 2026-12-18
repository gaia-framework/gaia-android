package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightCatchUp
import com.gaiaframework.gaia.core.model.insights.InsightContinuity
import com.gaiaframework.gaia.core.model.insights.InsightDiagnostics
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightFeedback
import com.gaiaframework.gaia.core.model.insights.InsightHistoryPreview
import com.gaiaframework.gaia.core.model.insights.InsightPage
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightPreview
import com.gaiaframework.gaia.core.model.insights.InsightQuietOptions
import com.gaiaframework.gaia.core.model.insights.InsightQuietReport
import com.gaiaframework.gaia.core.model.insights.InsightReceipt
import com.gaiaframework.gaia.core.model.insights.InsightReminder
import com.gaiaframework.gaia.core.model.insights.InsightResponse
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.InsightStatus
import com.gaiaframework.gaia.core.model.insights.InsightVoiceOffer
import com.gaiaframework.gaia.core.model.insights.PlanningQuery
import com.gaiaframework.gaia.core.model.insights.PlanningReview

interface InsightReviews {
    suspend fun evaluate(
        scope: InsightScope,
        revision: Long,
        query: PlanningQuery,
    ): PlanningReview

    suspend fun respond(
        item: Insight,
        action: InsightResponse,
        notificationId: String? = null,
    ): Insight

    suspend fun continuity(scope: InsightScope): InsightContinuity

    suspend fun changeContinuity(
        scope: InsightScope,
        revision: Long,
        change: ContinuityChange,
    ): InsightContinuity

    suspend fun catchUp(scope: InsightScope): InsightCatchUp

    suspend fun acknowledge(
        scope: InsightScope,
        checkpoint: String,
    ): Int

    suspend fun quiet(
        scope: InsightScope,
        preview: InsightQuietOptions? = null,
    ): InsightQuietReport
}

interface InsightRepository : InsightReviews {
    suspend fun status(): InsightStatus

    suspend fun diagnostics(): InsightDiagnostics

    suspend fun previewHistory(
        scope: InsightScope,
        revision: Long,
    ): InsightHistoryPreview

    suspend fun importHistory(
        scope: InsightScope,
        revision: Long,
        previewId: String,
        ids: Set<String>,
    ): Int

    suspend fun settings(
        status: InsightStatus,
        destinationsOnly: Boolean = false,
    ): InsightSettings

    suspend fun preferences(): InsightPreferences

    suspend fun update(
        previous: InsightPreferences,
        next: InsightPreferences,
    ): InsightPreferences

    suspend fun list(
        scope: InsightScope,
        feed: InsightFeed,
        after: String?,
    ): InsightPage

    suspend fun detail(id: String): Insight

    suspend fun feedback(
        item: Insight,
        action: InsightFeedback,
        until: String? = null,
    ): Insight

    suspend fun refresh(scope: InsightScope): Int

    suspend fun clearHistory(): Int

    suspend fun preview(
        item: Insight,
        action: String,
        reminder: InsightReminder? = null,
    ): InsightPreview

    suspend fun execute(
        item: Insight,
        previewId: String,
    ): InsightReceipt

    suspend fun offer(
        conversationId: String,
        sessionId: String,
        allowBriefing: Boolean,
    ): InsightVoiceOffer?

    suspend fun answerOffer(
        conversationId: String,
        sessionId: String,
        offer: InsightVoiceOffer.Briefing,
        accept: Boolean,
    ): String?
}

enum class InsightIssue { Unsupported, Conflict, Unavailable, Offline, Rejected }

class InsightFailure(
    val issue: InsightIssue,
) : RuntimeException()
