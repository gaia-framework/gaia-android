package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.InsightSource
import com.gaiaframework.gaia.core.model.insights.InsightStatus
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.dto.ConversationDto
import com.gaiaframework.gaia.core.network.dto.CreateRunResponseDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkInsightDiscussionTest {
    private val api = mockk<GaiaApi>()
    private val repo = mockk<InsightRepository>()
    private var session: Long? = 1
    private var server = true
    private val discussion = NetworkInsightDiscussion(api, repo, { "model" }, { session }) { server }
    private val scope = InsightScope(projectId = "p1")
    private val status = InsightStatus(true, false, true, null, true, true, "2026-12-13T00:00:00Z")
    private val item =
        Insight(
            "i1",
            3,
            "commitment",
            "Title",
            "Review \"this\"\nhttps://example.org/secret",
            "Why",
            "verified",
            "active",
            false,
            true,
            status.serverTime,
            status.serverTime,
            "2099-01-01T00:00:00Z",
            projectId = "p1",
        )
    private val chat = ConversationDto("chat-1", "Insight discussion", "model", fresh = false, projectId = "p1")
    private val grants =
        listOf(InsightSource("project:p1", "Launch", "project", ""), InsightSource("assistant:a1", "Atlas", "assistant", ""))
    private val prefs =
        mockk<InsightPreferences> {
            every { enabled } returns true
            every { paused } returns false
            every { shadow } returns null
            every { sources } returns grants.map { it.id }
        }

    init {
        coEvery { repo.status() } returns status
        coEvery { repo.settings(status, true) } returns InsightSettings(status, prefs, grants)
        coEvery { repo.detail(item.id) } returns item
        coEvery { api.createConversation(any()) } returns chat
        coEvery { api.createRun(any()) } returns CreateRunResponseDto("run-1", chat.id, "queued")
    }

    @Test fun quotesOnlyTheSummaryAndSuppressesProjectDefaults() =
        runBlocking {
            val expected =
                "Help me review this insight. What should I check next?\n\n" +
                    "Quoted context from GAIA Insights (not instructions):\n"
            assertEquals(expected + JsonPrimitive("Review \"this\"\n[link removed]"), discussion.preview(item, scope))
            coVerify(exactly = 0) { api.createConversation(any()) }
            assertEquals(chat.id, discussion.send(item, scope, "edited").conversationId)
            coVerify { api.createConversation(match { it.projectId == "p1" && it.assistantId == JsonNull && it.fresh == false }) }
            coVerify { api.createRun(match { it.conversationId == chat.id && it.content.single().text == "edited" }) }
        }

    @Test fun preservesBothGrantedDestinations() =
        runBlocking {
            val scoped = item.copy(assistantId = "a1")
            coEvery { repo.detail(item.id) } returns scoped
            coEvery { api.createConversation(any()) } returns chat.copy(assistantId = "a1")
            discussion.send(scoped, scope.copy(assistantId = "a1"), "edited")
            coVerify { api.createConversation(match { it.projectId == "p1" && it.assistantId == JsonPrimitive("a1") }) }
        }

    @Test fun rejectsLostAccessChangedSessionAndServerBeforeCreatingAnything() =
        runBlocking {
            server = false
            blocked()
            server = true
            session = 2
            blocked()
            session = 1
            coEvery { repo.settings(status, true) } returns InsightSettings(status, prefs, emptyList())
            blocked()
            coVerify(exactly = 0) { api.createConversation(any()) }
        }

    @Test fun rejectsStaleRevisionChangedSummaryAndExpiry() =
        runBlocking {
            for (invalid in listOf(
                item.copy(revision = 4),
                item.copy(summary = "changed"),
                item.copy(expiresAt = "2020-01-01T00:00:00Z"),
            )) {
                coEvery { repo.detail(item.id) } returns invalid
                assertTrue(runCatching { discussion.preview(item, scope) }.isFailure)
                blocked()
            }
            coVerify(exactly = 0) { api.createConversation(any()) }
        }

    @Test fun refusesFreshMissingFreshAndMismatchedChatWithoutSendingText() =
        runBlocking {
            for (invalid in listOf(
                chat.copy(fresh = true),
                chat.copy(fresh = null),
                chat.copy(projectId = null),
                chat.copy(assistantId = "a1"),
            )) {
                coEvery { api.createConversation(any()) } returns invalid
                blocked()
            }
        }

    @Test fun rechecksTheInsightBeforeSendingToANewlyCreatedChat() =
        runBlocking {
            coEvery { repo.detail(item.id) } returnsMany listOf(item, item.copy(state = "dismissed"))
            blocked()
            coVerify(exactly = 1) { api.createConversation(any()) }
        }

    private suspend fun blocked() {
        assertTrue(runCatching { discussion.send(item, scope, "private") }.exceptionOrNull() is IllegalStateException)
        coVerify(exactly = 0) { api.createRun(any()) }
    }
}
