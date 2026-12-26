package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionContractTest {
    private val task =
        """{"id":"demo","title":"T","repository":"Repo","branch":"main","host":"lab",
            "model":"m","state":"review","targetId":"target","version":4,"updatedAt":"now"}"""
    private val active = SessionPermissions(debug = true, autoApprove = true)
    private val access = CodeCapabilities(enabled = true, version = 1, sessionPermissions = true)
    private val writes = mutableListOf<Pair<String, JsonObject>>()
    private val client =
        CodeClient { path, body ->
            if (body != null) writes += path to Json.parseToJsonElement(body).jsonObject
            CodeReply(200, task)
        }

    @Test fun searchMatchesEveryTermWithoutChangingTheCatalog() {
        val catalog = listOf("openai/gpt-luna", "openai/gpt-4", "other/luna")
        assertEquals(catalog, catalog.matchingModels("  "))
        assertEquals(listOf(catalog.first()), catalog.matchingModels("LUNA  OpenAI"))
        assertEquals(listOf(catalog.first(), catalog.last()), catalog.matchingModels("lun"))
        assertTrue(catalog.matchingModels("-absent").isEmpty())
    }

    @Test fun manualTurnsOnlySendExplicitFlagsAndQueuesNeverForwardGrants() =
        runTest {
            val existing = client.detail("demo").copy(permissions = active)
            client.submit(CodeCommand.Start("target", "hello", permissions = active))
            val both = Json.parseToJsonElement("""{"debug":true,"autoApprove":true}""")
            assertEquals(both, writes.last().second["permissions"])
            client.submit(CodeCommand.Turn(existing, "follow-up", permissions = active))
            assertEquals(both, writes.last().second["permissions"])
            client.submit(CodeCommand.Turn(existing, "opt out", permissions = SessionPermissions.Off))
            val off = Json.parseToJsonElement("""{"debug":false,"autoApprove":false}""")
            assertEquals(off, writes.last().second["permissions"])
            client.submit(CodeCommand.Turn(existing, "handoff"))
            assertFalse("permissions" in writes.last().second)
            client.submit(CodeCommand.Queue(existing.copy(state = "running", attempt = "active"), "next"))
            assertFalse("permissions" in writes.last().second)
            val invalid = runCatching { client.submit(CodeCommand.Turn(existing, "both", allowDebug = true, permissions = active)) }
            assertTrue(invalid.exceptionOrNull() is IllegalArgumentException)
            assertEquals(5, writes.size)
        }

    @Test fun revokeOnlySendsTheTwoFalseFlagsAndExactVersion() =
        runTest {
            val session = client.detail("demo").copy(permissions = active)
            client.revokePermissions(session, access)
            assertEquals("code/sessions/demo/permissions", writes.single().first)
            val expected = Json.parseToJsonElement("""{"version":4,"permissions":{"debug":false,"autoApprove":false}}""")
            assertEquals(expected, writes.single().second)
            val disabled = runCatching { client.revokePermissions(session, access.copy(sessionPermissions = false)) }
            assertTrue(disabled.exceptionOrNull() is IllegalArgumentException)
            assertEquals(1, writes.size)
        }
}
