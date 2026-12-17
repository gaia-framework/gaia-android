package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.InsightReviews
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightFeedback
import com.gaiaframework.gaia.core.model.insights.InsightPage
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightQuietOptions
import com.gaiaframework.gaia.core.model.insights.InsightReminder
import com.gaiaframework.gaia.core.model.insights.InsightResponse
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.InsightStatus
import com.gaiaframework.gaia.core.model.insights.InsightVoiceOffer
import com.gaiaframework.gaia.core.model.insights.PlanningQuery
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.core.network.dto.insights.ExecuteRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightFeedbackDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightHistoryRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightQuietRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightReviewRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.PreviewRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.VoiceRequestDto
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject

class NetworkInsightRepository
    @Inject
    constructor(
        private val api: InsightApi,
    ) : InsightRepository,
        InsightReviews by NetworkInsightReviews(api) {
        override suspend fun status() = request(discovery = true) { api.status().toDomain() }

        override suspend fun diagnostics() = request(discovery = true) { api.diagnostics().toDomain() }

        override suspend fun previewHistory(
            scope: InsightScope,
            revision: Long,
        ) = request(discovery = true) {
            api.previewHistory(InsightHistoryRequestDto(revision, scope.projectId, scope.assistantId)).toDomain()
        }

        override suspend fun importHistory(
            scope: InsightScope,
            revision: Long,
            previewId: String,
            ids: Set<String>,
        ) = request(discovery = true) {
            api.importHistory(InsightHistoryRequestDto(revision, scope.projectId, scope.assistantId, previewId, ids.toList())).imported
        }

        override suspend fun preferences() = request { api.preferences().toDomain() }

        override suspend fun settings(
            status: InsightStatus,
            destinationsOnly: Boolean,
        ) = request {
            val prefs = api.preferences().toDomain()
            val sources = api.sources(true.takeIf { destinationsOnly }).sources
            InsightSettings(status, prefs, sources.map { it.toDomain() })
        }

        override suspend fun update(
            previous: InsightPreferences,
            next: InsightPreferences,
        ) = request {
            api.update(next.patch(previous)).toDomain()
        }

        override suspend fun list(
            scope: InsightScope,
            feed: InsightFeed,
            after: String?,
        ): InsightPage =
            request {
                val parameters =
                    buildMap {
                        scope.projectId?.let { put("projectId", it) }
                        scope.assistantId?.let { put("assistantId", it) }
                        after?.let { put("after", it) }
                        if (feed == InsightFeed.History) put("history", "true")
                    }
                val page = if (feed == InsightFeed.Briefing) api.briefing(parameters) else api.list(parameters)
                val items = page.items.filter { it.projectId == scope.projectId && it.assistantId == scope.assistantId }
                page.copy(items = items).toDomain()
            }

        override suspend fun detail(id: String) =
            request {
                if (!id.matches(opaqueId)) throw InsightFailure(InsightIssue.Unavailable)
                val item = api.detail(id)
                if (item.id != id) throw InsightFailure(InsightIssue.Unavailable)
                item.toDomain()
            }

        override suspend fun feedback(
            item: Insight,
            action: InsightFeedback,
            until: String?,
        ) = request {
            val key = if (action == InsightFeedback.WrongTiming) "wrong_timing" else action.name.lowercase()
            api.feedback(item.id, InsightFeedbackDto(item.revision, key, until)).toDomain()
        }

        override suspend fun refresh(scope: InsightScope) =
            request {
                val body =
                    buildJsonObject {
                        scope.projectId?.let { put("projectId", it) }
                        scope.assistantId?.let { put("assistantId", it) }
                    }
                api.refresh(body).queued
            }

        override suspend fun clearHistory() = request { api.clearHistory().cleared }

        override suspend fun preview(
            item: Insight,
            action: String,
            reminder: InsightReminder?,
        ) = request {
            require(action in item.actions)
            require(reminder == null || action == "create_reminder")
            val body = PreviewRequestDto(item.revision, action, reminder?.timing?.value, reminder?.remindAt?.toString())
            api.preview(item.id, body).toDomain().copy(action = action)
        }

        override suspend fun execute(
            item: Insight,
            previewId: String,
        ) = request {
            api.execute(item.id, ExecuteRequestDto(item.revision, previewId)).toDomain()
        }

        override suspend fun offer(
            conversationId: String,
            sessionId: String,
            allowBriefing: Boolean,
        ) = request {
            val input = VoiceRequestDto(conversationId, sessionId, briefing = true.takeIf { allowBriefing })
            try {
                api.offer(input).toOffer(allowBriefing)
            } catch (failure: HttpException) {
                // A legacy server strictly rejects the extra request field before making an offer.
                if (!allowBriefing || failure.code() != 400) throw failure
                api.offer(input.copy(briefing = null)).toOffer(allowBriefing = false)
            }
        }

        override suspend fun answerOffer(
            conversationId: String,
            sessionId: String,
            offer: InsightVoiceOffer.Briefing,
            accept: Boolean,
        ) = request {
            val answer = if (accept) "accept" else "decline"
            api.offer(VoiceRequestDto(conversationId, sessionId, offerId = offer.id, answer = answer)).audioText(accept)
        }
    }

private class NetworkInsightReviews(
    private val api: InsightApi,
) : InsightReviews {
    override suspend fun respond(
        item: Insight,
        action: InsightResponse,
        notificationId: String?,
    ) = request {
        if (!item.id.matches(opaqueId)) throw InsightFailure(InsightIssue.Unavailable)
        val result = api.respond(item.id, item.responseCommand(action, notificationId)).toDomain()
        if (result.id != item.id || result.projectId != item.projectId || result.assistantId != item.assistantId) {
            throw InsightFailure(InsightIssue.Unavailable)
        }
        result
    }

    override suspend fun evaluate(
        scope: InsightScope,
        revision: Long,
        query: PlanningQuery,
    ) = request(discovery = true) { api.evaluate(scope, revision, query) }

    override suspend fun continuity(scope: InsightScope) =
        request {
            api.continuity(scope.projectId, scope.assistantId).toDomain()
        }

    override suspend fun changeContinuity(
        scope: InsightScope,
        revision: Long,
        change: ContinuityChange,
    ) = request {
        api.changeContinuity(change.command(scope, revision)).toDomain()
    }

    override suspend fun catchUp(scope: InsightScope) =
        request(discovery = true) {
            api.catchUp(scope.projectId, scope.assistantId).toDomain(scope)
        }

    override suspend fun acknowledge(
        scope: InsightScope,
        checkpoint: String,
    ) = request(discovery = true) {
        api.acknowledge(InsightReviewRequestDto(checkpoint, scope.projectId, scope.assistantId)).reviewed
    }

    override suspend fun quiet(
        scope: InsightScope,
        preview: InsightQuietOptions?,
    ) = request(discovery = true) {
        api.quiet(InsightQuietRequestDto(scope.projectId, scope.assistantId, preview?.toDto())).toDomain()
    }
}

private val opaqueId = Regex("[A-Za-z0-9_-]{1,160}")

private inline fun <T> request(
    discovery: Boolean = false,
    call: () -> T,
): T =
    try {
        call()
    } catch (failure: HttpException) {
        val issue =
            when (failure.code()) {
                404 -> if (discovery) InsightIssue.Unsupported else InsightIssue.Unavailable
                409, 412 -> InsightIssue.Conflict
                401, 403, 410 -> InsightIssue.Unavailable
                else -> InsightIssue.Rejected
            }
        throw InsightFailure(issue)
    } catch (_: IOException) {
        throw InsightFailure(InsightIssue.Offline)
    } catch (_: SerializationException) {
        throw InsightFailure(InsightIssue.Unsupported)
    }
