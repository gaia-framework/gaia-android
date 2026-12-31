package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentDelegationTest {
    private val snapshot =
        """{"id":"demo","title":"Design","repository":"Demo","branch":"main","host":"managed",
            "model":"Example","state":"review","version":1,"updatedAt":"now"}"""

    @Test
    fun advertiseKnownModesOnlyAndLeaveExistingCreatesUnchanged() =
        runTest {
            val modes = mutableListOf<String?>()
            val transport =
                CodeTransport { route, body ->
                    when (route) {
                        "code/capabilities" -> CodeReply(200, """{"version":1,"enabled":true,"delegationModes":["team","new"]}""")
                        "code/sessions" -> {
                            val json = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                            modes += json["delegation"]?.jsonPrimitive?.content
                            CodeReply(202, snapshot)
                        }
                        "code/voice/start" -> {
                            val json = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                            modes +=
                                json
                                    .getValue("newTask")
                                    .jsonObject["delegation"]
                                    ?.jsonPrimitive
                                    ?.content
                            CodeReply(200, """{"id":"demo"}""")
                        }
                        else -> error(route)
                    }
                }
            val code = CodeClient(transport)
            val access = code.capabilities()
            assertTrue(access.supportsDelegation(null))
            assertTrue(access.supportsDelegation("team"))
            assertFalse(access.supportsDelegation("standard"))
            assertFalse(access.supportsDelegation("new"))

            val plain = code.submit(CodeCommand.Start("fixture", "Build"))
            assertNull(plain.delegation)
            code.submit(CodeCommand.Start("fixture", "Review", delegation = "team"))
            val calls = CodeSpeech(transport)
            val voice = SpeechChoice("fixture", "sample", "default")
            calls.start(null, voice, VoiceTask("fixture", "Example"))
            calls.start(null, voice, VoiceTask("fixture", "Example", delegation = "team"))
            assertEquals(listOf(null, "team", null, "team"), modes)
        }

    @Test
    fun agentUsageStaysAttachedToTheAgentAfterReload() =
        runTest {
            val team =
                snapshot.dropLast(1) +
                    ""","delegation":"team","history":[{"prompt":"Inspect","activity":{"id":"run","status":"completed",
                        "startedAt":"now","agents":[{"id":"agent","name":"Design","team":"UX","status":"completed",
                        "summary":"Readable","task":"Check contrast","model":"Example","updatedAt":"now",
                        "context":{"inputTokens":12,"usableTokens":80,"windowTokens":100,
                        "reservedOutputTokens":20,"accuracy":"measured","at":"now"}}]}}]}"""
            val code = CodeClient { _, _ -> CodeReply(200, team) }
            val result = code.detail("demo")
            assertEquals("team", result.delegation)
            val activity = requireNotNull(result.history.single().activity)
            assertNull(activity.context)
            assertEquals(
                12L,
                activity.agents
                    .single()
                    .context
                    ?.inputTokens,
            )
            assertEquals("Readable", activity.agents.single().summary)
        }
}
