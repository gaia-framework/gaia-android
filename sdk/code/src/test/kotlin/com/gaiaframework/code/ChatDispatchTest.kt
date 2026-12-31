package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatDispatchTest {
    private val draft = "a".repeat(64)
    private val conversation = "chat 1&more"
    private val task =
        """{"id":"one","title":"Fix","repository":"Calendar","branch":"main","host":"Local","model":"test","targetId":"calendar",
        "state":"running","version":1,"updatedAt":"now"}"""

    @Test
    fun existingSessionReadersKeepTheirNoArgumentOverride() =
        runTest {
            val urls = mutableListOf<String>()
            val api =
                CodeClient { path, _ ->
                    urls += path
                    CodeReply(200, """{"sessions":[]}""")
                }
            val wrapper =
                object : CodeSessions by api {
                    override suspend fun sessions() = api.sessions()
                }
            wrapper.sessions()
            wrapper.sessions("chat")
            assertEquals(listOf("code/sessions", "code/sessions?origin=chat"), urls)
        }

    @Test
    fun everyPageIsScopedAndAnUnboundOrDifferentOriginIsNeverReturned() =
        runTest {
            val urls = mutableListOf<String>()
            val row = task.dropLast(1) + ""","origin":"$conversation","draftId":"$draft"}"""
            val api =
                CodeClient { url, _ ->
                    urls += url
                    if (urls.size == 1) {
                        CodeReply(200, """{"sessions":[$task,${row.replace(conversation, "other")}],"next":"x+y"}""")
                    } else {
                        CodeReply(200, """{"sessions":[$row]}""")
                    }
                }
            assertEquals(draft, api.sessions(conversation).single().draftId)
            assertEquals(listOf("code/sessions?origin=chat%201%26more", "code/sessions?origin=chat%201%26more&cursor=x%2By"), urls)
            assertTrue(runCatching { api.sessions("") }.isFailure)
            assertEquals(2, urls.size)
        }

    @Test
    fun draftsUseTheSameRequestIdAsWebAndSendOnlyOneRepository() =
        runTest {
            val api =
                CodeClient { path, body ->
                    assertEquals("code/sessions", path)
                    val payload = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    assertEquals(setOf("origin", "requestId", "targetId", "additionalTargetIds", "model", "prompt"), payload.keys)
                    assertEquals(""""draft-$draft"""", payload["requestId"].toString())
                    assertEquals("[]", payload["additionalTargetIds"].toString())
                    assertEquals(""""$conversation"""", payload["origin"].toString())
                    CodeReply(202, task)
                }
            val start =
                CodeCommand.Start("calendar", "Fix", "test", additionalTargetIds = emptyList(), origin = conversation, draftId = draft)
            assertEquals("one", api.submit(start).id)
            val wrong = CodeClient { _, _ -> CodeReply(202, task.dropLast(1) + ""","origin":"elsewhere"}""") }
            assertTrue(runCatching { wrong.submit(start) }.exceptionOrNull() is CodeFailure)
            assertTrue(runCatching { CodeCommand.Start("calendar", "Fix", origin = conversation) }.isFailure)
            assertTrue(runCatching { CodeCommand.Start("calendar", "Fix", draftId = draft) }.isFailure)
        }
}
