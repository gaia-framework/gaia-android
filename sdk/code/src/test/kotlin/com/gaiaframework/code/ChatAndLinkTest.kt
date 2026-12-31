package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatAndLinkTest {
    private val chat =
        """{"id":"demo","title":"Topic","repository":"Chat","branch":"","host":"GAIA","model":"m","state":"review",
           "targetId":"@chat","chatOnly":true,"suggestedTargetId":"calendar","version":1,"updatedAt":"now"}"""
    private val attached =
        """{"id":"demo","title":"Topic","repository":"Calendar","branch":"feature/test","host":"Mac","model":"m","state":"running",
           "baseBranch":"dev","accessMode":"read","targetId":"calendar","version":2,"updatedAt":"now"}"""

    @Test
    fun strictNavigationLinksAndTrustedWebOrigin() {
        val id = "Task_2-4"
        val link = "gaia-code://session/$id"
        assertEquals(link, CodeHandoff.link(id))
        assertEquals(id, CodeHandoff.linkedSession(link))
        val invalid = listOf("host@session/a", "session:22/a", "session//a", "session/%41", "session/", "session/..")
        invalid.forEach { assertNull(CodeHandoff.linkedSession("gaia-code://$it")) }
        listOf("?", "?server=bad", "#", "#id", "/more", "/", "%20", " ", "\n").forEach {
            assertNull(CodeHandoff.linkedSession(link + it))
        }
        assertNull(CodeHandoff.link("a".repeat(129)))
        assertNull(CodeHandoff.webLink("../", "https://example.org"))
        listOf(null, "http://example.org", "https://user@example.org", "https://example.org:0")
            .forEach { assertNull(CodeHandoff.webLink(id, it)) }
        listOf("/code", "/?", "#", "/?session=secret", ":65536", ":").forEach {
            assertNull(CodeHandoff.webLink(id, "https://example.org$it"))
        }
        assertEquals("https://example.org:8443/?session=$id", CodeHandoff.webLink(id, "https://example.org:8443/"))
    }

    @Test
    fun chatAttachesOnlyOnAnExplicitTurn() =
        runTest {
            val bodies = mutableListOf<String>()
            val client =
                CodeClient { path, body ->
                    bodies += requireNotNull(body)
                    assertEquals(if (bodies.size == 1) "code/sessions" else "code/sessions/demo/turns", path)
                    CodeReply(202, if (bodies.size == 3) attached else chat)
                }
            val session = client.submit(CodeCommand.Start(CHAT_TARGET, "Explain", "m"))
            assertEquals(setOf("requestId", "prompt", "model", "chatOnly"), Json.parseToJsonElement(bodies.first()).jsonObject.keys)
            assertEquals("calendar", session.suggestedTargetId)
            client.submit(CodeCommand.Turn(session, "Tell me more"))
            assertFalse(bodies[1].contains("targetId"))
            val choice = RepositorySelection("calendar", "feature/test", "read", "dev", emptyList())
            val task = client.submit(CodeCommand.Turn(session, "Continue here", attach = choice))
            assertFalse(task.chatOnly)
            assertEquals("calendar", task.targetId)
            assertEquals(
                setOf("requestId", "prompt", "version", "targetId", "accessMode", "baseBranch", "additionalTargetIds", "branchName"),
                Json.parseToJsonElement(bodies.last()).jsonObject.keys,
            )
            assertTrue(runCatching { CodeCommand.Turn(task, "Change", attach = choice) }.isFailure)
            assertTrue(runCatching { client.submit(CodeCommand.Turn(session, "Wrong response", attach = choice)) }.isFailure)
            assertTrue(runCatching { client.submit(CodeCommand.Start(CHAT_TARGET, "Debug", allowDebug = true)) }.isFailure)
            assertEquals(4, bodies.size)
        }
}
