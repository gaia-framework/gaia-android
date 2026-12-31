package com.gaiaframework.code

import com.gaiaframework.code.agents.AgentRole
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTranscriptTest {
    private val snapshot =
        """{"id":"demo","title":"Review","repository":"Demo","branch":"main","host":"managed",
            "model":"Example","state":"review","version":1,"updatedAt":"now","delegation":"team","agentEdits":true,
            "history":[{"prompt":"Test","activity":{"id":"lead","startedAt":"now","status":"completed",
            "agents":[{"id":"worker","name":"Tester","task":"Check layout","status":"completed","model":"Example",
            "updatedAt":"now","workspace":"isolated","integration":"pending",
            "changes":[{"path":"guide.md","additions":14,"deletions":3}]}]}}]}"""

    @Test fun transcriptKeepsServerOrderAndEscapesEachParameter() =
        runTest {
            var calls = 0
            val client =
                CodeClient { path, body ->
                    calls++
                    assertNull(body)
                    val route = "code/sessions/A%20B/agents/test%23%25?activity=lead%20%26%2F%2B"
                    if (calls == 1) {
                        assertEquals(route, path)
                        CodeReply(
                            200,
                            """{"messages":[
                                {"id":"two","role":"tool","text":"Read guide.md","at":"now","extra":true},
                                {"id":"one","role":"assistant","text":"Done","at":"now"}],"before":"a/+?&= b"}""",
                        )
                    } else {
                        assertEquals("$route&before=a%2F%2B%3F%26%3D%20b", path)
                        CodeReply(200, """{"messages":[{"id":"first","role":"lead","text":"Task","at":"now"}]}""")
                    }
                }
            val newest = client.agentTranscript("A B", "lead &/+", "test#%")
            assertEquals(listOf("two", "one"), newest.messages.map { it.id })
            assertEquals(AgentRole.TOOL, newest.messages.first().role)
            val older = client.agentTranscript("A B", "lead &/+", "test#%", newest.before)
            assertNull(older.before)
            assertEquals(AgentRole.LEAD, older.messages.single().role)
        }

    @Test fun rejectAmbiguousIdsPrivateRolesAndRepeatedCursors() =
        runTest {
            var calls = 0
            val client =
                CodeClient { _, _ ->
                    calls++
                    when (calls) {
                        1 -> CodeReply(200, """{"messages":[{"id":"a","role":"private","text":"unavailable","at":"now"}]}""")
                        2 -> CodeReply(200, """{"messages":[],"before":"cursor"}""")
                        else -> CodeReply(404, "")
                    }
                }
            for (id in listOf("", "..", "a/b", "a\\b", "a\nb")) {
                val result = runCatching { client.agentTranscript("task", "activity", id) }
                assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            }
            assertEquals(0, calls)
            val failure = runCatching { client.agentTranscript("demo", "lead", "worker") }.exceptionOrNull()
            assertTrue(failure is SerializationException)
            val loop = runCatching { client.agentTranscript("demo", "lead", "worker", "cursor") }.exceptionOrNull()
            assertTrue(loop is IllegalArgumentException)
            val absent = runCatching { client.agentTranscript("demo", "lead", "worker") }.exceptionOrNull()
            assertEquals(404, (absent as CodeFailure).status)
        }

    @Test fun parallelChangesRequireAnExplicitModeAndOptInIncludingVoice() =
        runTest {
            val flags = mutableListOf<String?>()
            val workspaces = mutableListOf<String?>()
            val transport =
                CodeTransport { route, body ->
                    val request = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    val payload = request["newTask"]?.jsonObject ?: request
                    flags += payload["agentEdits"]?.jsonPrimitive?.content
                    workspaces += payload["agentWorkspace"]?.jsonPrimitive?.content
                    if (route == "code/voice/start") CodeReply(200, """{"id":"voice"}""") else CodeReply(200, snapshot)
                }
            val code = CodeClient(transport)
            val speech = CodeSpeech(transport)
            val voice = SpeechChoice("provider", "model", "default")
            code.submit(CodeCommand.Start("fixture", "Test", delegation = "team"))
            val start = CodeCommand.Start("fixture", "Test", delegation = "team", agentEdits = true, agentWorkspace = "shared")
            val session = code.submit(start)
            assertTrue(session.agentEdits)
            val worker = requireNotNull(session.history.single().activity).agents.single()
            assertEquals("isolated", worker.workspace)
            assertEquals("pending", worker.integration)
            assertEquals(14, worker.changes.single().additions)
            val task = VoiceTask("fixture", "model", delegation = "standard")
            speech.start(null, voice, task)
            speech.start(null, voice, task.copy(agentEdits = true, agentWorkspace = "shared"))
            assertTrue(runCatching { code.submit(CodeCommand.Start("fixture", "Test", agentEdits = true)) }.isFailure)
            assertTrue(runCatching { speech.start(null, voice, task.copy(agentEdits = true, delegation = null)) }.isFailure)
            assertTrue(runCatching { speech.start(null, voice, task.copy(agentWorkspace = "bad")) }.isFailure)
            speech.start(null, voice, task.copy(agentEdits = true, expectedBase = "base", agentWorkspace = "isolated"))
            assertEquals(listOf(null, "true", null, "true", "true"), flags)
            assertEquals(listOf(null, "shared", null, "shared", "isolated"), workspaces)
        }

    @Test fun localTargetsNeedBothEditingCapabilitiesAndAConfiguredMode() {
        val target = CodeTarget("main", "Docs", "main", "Cloud")
        val access = CodeCapabilities(agentEdits = true, targets = listOf(target), delegationModes = listOf("standard"))
        assertTrue(access.supportsAgentEdits("standard", target.id))
        assertFalse(access.supportsAgentEdits("standard", "missing"))
        assertFalse(access.supportsAgentEdits("team", target.id))
        assertFalse(access.supportsAgentEdits(null, target.id))
        assertFalse(access.copy(agentEdits = false).supportsAgentEdits("standard", target.id))
        val local = access.copy(targets = listOf(target.copy(local = true)))
        assertFalse(local.supportsAgentEdits("standard", target.id))
        assertFalse(local.copy(agentEdits = false, localAgentEdits = true).supportsAgentEdits("standard", target.id))
        assertTrue(local.copy(localAgentEdits = true).supportsAgentEdits("standard", target.id))
        assertFalse(local.copy(sharedAgentEdits = true).supportsAgentWorkspace("standard", target.id, "shared"))
        assertFalse(local.copy(localAgentEdits = true).supportsAgentWorkspace("standard", target.id, "shared"))
        assertTrue(local.copy(localAgentEdits = true, sharedAgentEdits = true).supportsAgentWorkspace("standard", target.id, "shared"))
        assertFalse(access.supportsAgentWorkspace("standard", target.id, "unsupported"))
    }
}
