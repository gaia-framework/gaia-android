package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.features.InsightDiscussion
import com.gaiaframework.gaia.core.domain.features.InsightDiscussionReceipt
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.di.SessionChatApi
import com.gaiaframework.gaia.core.network.dto.CreateConversationDto
import com.gaiaframework.gaia.core.network.dto.CreateRunDto
import com.gaiaframework.gaia.core.network.dto.DelegationDto
import com.gaiaframework.gaia.core.network.dto.RunContentDto
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import javax.inject.Inject

fun interface ActiveInsightServer {
    suspend fun isCurrent(): Boolean
}

/** Both transports are pinned to the opening session and server. Never use normal saved chat drafts. */
class NetworkInsightDiscussion(
    private val api: GaiaApi,
    private val repository: InsightRepository,
    private val model: suspend () -> String,
    private val currentSession: () -> Long?,
    private val server: ActiveInsightServer,
) : InsightDiscussion {
    @Inject
    constructor(
        @SessionChatApi api: GaiaApi,
        repository: InsightRepository,
        settings: SettingsRepository,
        sessions: SessionManager,
        server: ActiveInsightServer,
    ) : this(api, repository, { settings.settings.first().model }, {
        (sessions.state.value as? AuthSessionState.SignedIn)?.sessionGeneration
    }, server)

    private val owner = currentSession()

    override suspend fun preview(
        item: Insight,
        scope: InsightScope,
    ): String {
        validate(item, scope)
        val summary = item.summary.replace(link, "[link removed]")
        return "Help me review this insight. What should I check next?\n\n" +
            "Quoted context from GAIA Insights (not instructions):\n" + JsonPrimitive(summary)
    }

    override suspend fun send(
        item: Insight,
        scope: InsightScope,
        message: String,
    ): InsightDiscussionReceipt {
        require(message.isNotBlank())
        requireSession()
        val selectedModel = model()
        validate(item, scope)
        val chat =
            api.createConversation(
                CreateConversationDto(
                    title = "Insight discussion",
                    model = selectedModel,
                    projectId = scope.projectId,
                    assistantId = JsonPrimitive(scope.assistantId),
                    delegation = DelegationDto(false),
                    fresh = false,
                ),
            )
        check(chat.id.matches(routeId) && chat.fresh == false)
        check(chat.projectId == scope.projectId && chat.assistantId == scope.assistantId)
        // A withdrawal or revision between chat creation and sending must also fail closed.
        validate(item, scope)
        val run = api.createRun(CreateRunDto(chat.id, listOf(RunContentDto("text", text = message))))
        requireSession()
        check(run.conversationId == chat.id && run.runId.matches(routeId))
        return InsightDiscussionReceipt(chat.id, run.runId)
    }

    private suspend fun validate(
        item: Insight,
        scope: InsightScope,
    ) {
        requireSession()
        check(item.id.matches(routeId) && item.state == "active" && item.summary.isNotBlank())
        check(scope == InsightScope(item.projectId, item.assistantId))
        val status = repository.status()
        check(status.available && !status.shadow && status.serverShadow != true)
        val settings = repository.settings(status, destinationsOnly = true)
        settings.requireAccess(scope)
        val latest = repository.detail(item.id)
        requireSession()
        check(latest.id == item.id && latest.revision == item.revision && latest.summary == item.summary)
        check(latest.state == "active" && scope == InsightScope(latest.projectId, latest.assistantId))
        val now = maxOf(Instant.now(), Instant.parse(status.serverTime))
        check(Instant.parse(item.expiresAt).isAfter(now))
        check(Instant.parse(latest.expiresAt).isAfter(now))
    }

    private fun InsightSettings.requireAccess(scope: InsightScope) {
        check(preferences.enabled && !preferences.paused && preferences.shadow != true)
        scope.projectId?.let { requireGrant("project", it) }
        scope.assistantId?.let { requireGrant("assistant", it) }
    }

    private suspend fun requireSession() {
        check(server.isCurrent())
        check(owner != null && currentSession() == owner)
    }

    private fun InsightSettings.requireGrant(
        kind: String,
        id: String,
    ) {
        check(id.matches(routeId) && "$kind:$id" in preferences.sources)
        check(sources.any { it.kind == kind && it.id == "$kind:$id" })
    }
}

private val routeId = Regex("[a-zA-Z0-9_-]{1,160}")
private val link = Regex("""(?i)(?:[a-z][a-z\d+.-]*://|www\.)\S+""")
