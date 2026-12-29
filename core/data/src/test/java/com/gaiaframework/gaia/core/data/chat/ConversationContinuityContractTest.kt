package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.HistoryUnavailable
import com.gaiaframework.gaia.core.domain.chat.PageRequest
import com.gaiaframework.gaia.core.domain.chat.StalePage
import com.gaiaframework.gaia.core.domain.chat.preview
import com.gaiaframework.gaia.core.domain.chat.transcript
import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.network.GaiaApi
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class ConversationContinuityContractTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }
    private val api =
        Retrofit
            .Builder()
            .baseUrl(server.url("/api/v1/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(GaiaApi::class.java)
    private val repository = NetworkConversationRepository(api, mockk())
    private val summary = """{"id":"chat","title":"GAIA","model":"model","pinRevision":4,"pinnedAt":"2026-12-01T00:00:00Z"}"""
    private val message = """{"id":"m","conversationId":"chat","role":"assistant","sequence":100000,"content":"Ready"}"""

    @After fun shutdown() = server.shutdown()

    @Test fun settingAndClearingInstructionsSendOnlyTheInstructionsField() =
        runBlocking {
            for (instructions in listOf("Use short answers.\nKeep examples.", "")) {
                server.enqueue(MockResponse().setResponseCode(200))
                repository.updateInstructions("chat", instructions)
                val request = server.takeRequest()
                assertEquals("PUT", request.method)
                assertEquals("/api/v1/conversations/chat", request.path)
                val expected = JsonObject(mapOf("instructions" to JsonPrimitive(instructions)))
                assertEquals(expected, json.parseToJsonElement(request.body.readUtf8()))
            }
        }

    @Test fun pinnedConversationRetainsTeamAndPaging() =
        runBlocking {
            val chat =
                """{"id":"chat","title":"Team","model":"model","pinRevision":4,"pinnedAt":"2026-12-01T00:00:00Z",
                    "messagePagingSupported":true,"delegation":{"enabled":true,"mode":"team","teamId":"review"}}"""
            server.enqueue(MockResponse().setBody(chat))
            val row = repository.conversation("chat")
            assertEquals("review", row.agentTeam?.presetId)
            assertTrue(row.delegationEnabled)
            assertEquals(true, row.messagePagingSupported)
            assertEquals(4L, row.pinRevision)
            assertEquals("2026-12-01T00:00:00Z", row.pinnedAt)
        }

    @Test fun pinSendsObservedRevisionAndDesiredState() =
        runBlocking {
            server.enqueue(MockResponse().setBody(summary))
            val row = repository.pin("chat", true, 3)
            assertEquals(4L, row.pinRevision)
            assertEquals("2026-12-01T00:00:00Z", row.pinnedAt)
            val request = server.takeRequest()
            assertEquals("PUT", request.method)
            assertEquals("/api/v1/conversations/chat/pin", request.path)
            val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
            assertEquals(JsonPrimitive(true), body["pinned"])
            assertEquals(JsonPrimitive(3), body["pinRevision"])
            assertEquals(setOf("pinned", "pinRevision", "clientMutationId"), body.keys)
        }

    @Test fun cursorRemainsOpaqueAndTypedSourceIsSeparate() =
        runBlocking {
            val source = """{"conversationId":"prior","messageId":"msg","title":"Release"}"""
            val row = message.dropLast(1) + ""","conversationSources":[$source,$source,{"title":"bad"}]}"""
            server.enqueue(
                MockResponse().setBody("""{"messages":[$row],"olderCursor":"c1","latestMessageSequence":100000,"atLatest":true}"""),
            )
            val page = repository.transcript("chat", PageRequest(before = "a/b+c=d"), true)
            assertEquals(100000L, page.latest)
            assertEquals("c1", page.older)
            assertEquals(
                "prior",
                page.messages
                    .single()
                    .conversationSources
                    .single()
                    .conversationId,
            )
            assertNull(page.messages.single().webSources)
            val request = checkNotNull(server.takeRequest().requestUrl)
            assertEquals("a/b+c=d", request.queryParameter("before"))
            assertEquals("50", request.queryParameter("limit"))
            assertEquals("true", request.queryParameter("includeIntermediate"))
            assertNull(request.queryParameter("after"))
        }

    @Test fun previewRequiresOriginAndAnswerAndNeverAcknowledges() =
        runBlocking {
            server.enqueue(MockResponse().setBody("""{"messages":[$message],"atLatest":true}"""))
            val source = ConversationSource("chat", "m", "Release")
            val preview = repository.preview(source, "origin", "answer")
            assertEquals("m", preview.message?.id)
            val url = checkNotNull(server.takeRequest().requestUrl)
            assertEquals("/api/v1/conversations/chat/messages/page", url.encodedPath)
            assertEquals("m", url.queryParameter("aroundMessageId"))
            assertEquals("origin", url.queryParameter("sourceConversationId"))
            assertEquals("answer", url.queryParameter("answerMessageId"))
            assertEquals("1", url.queryParameter("limit"))
            server.enqueue(MockResponse().setResponseCode(404))
            assertNull(repository.preview(source, "origin", "answer").message)
            assertEquals(2, server.requestCount)
        }

    @Test fun forbiddenAndStaleResponsesCannotTriggerLegacyReads() =
        runBlocking {
            server.enqueue(MockResponse().setResponseCode(403))
            val denied = runCatching { repository.transcript("chat", PageRequest(), true) }
            assertTrue(denied.exceptionOrNull() is HistoryUnavailable)
            server.enqueue(MockResponse().setResponseCode(409))
            val stale = runCatching { repository.page("chat", PageRequest(before = "expired")) }
            assertTrue(stale.exceptionOrNull() is StalePage)
            assertEquals(2, server.requestCount)
        }

    @Test fun deletedAnchorReturnsToAnAuthorizedTailAndNeverFallsBackToTheArray() =
        runBlocking {
            val supported = summary.dropLast(1) + ""","messagePagingSupported":true}"""
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setBody(supported))
            server.enqueue(MockResponse().setBody("""{"messages":[$message],"atLatest":true}"""))
            val page = repository.page("chat", PageRequest(around = "deleted"))
            assertEquals("m", page.messages.single().id)
            server.takeRequest()
            server.takeRequest()
            val url = checkNotNull(server.takeRequest().requestUrl)
            assertEquals("/api/v1/conversations/chat/messages/page", url.encodedPath)
            assertNull(url.queryParameter("aroundMessageId"))
        }

    @Test fun verifiedDowngradeCanUseArray() =
        runBlocking {
            server.enqueue(MockResponse().setResponseCode(405))
            server.enqueue(MockResponse().setBody(summary))
            server.enqueue(MockResponse().setBody("[$message]"))
            val result = repository.transcript("chat", PageRequest(), true)
            assertEquals("m", result.messages.single().id)
            assertEquals(3, server.requestCount)
        }
}
