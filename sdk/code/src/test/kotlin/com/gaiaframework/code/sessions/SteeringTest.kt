package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SteeringTest {
    private val running =
        """{"id":"demo","title":"Demo","repository":"Demo","branch":"main","host":"lab","model":"A",
            "state":"running","version":4,"updatedAt":"now","attempt":"run-1","queuedPrompt":"Next",
            "reasoningEffort":"high","permissions":{"autoApprove":true,"debug":true}}"""
    private val live = running.dropLast(1) + ""","steerable":true}"""
    private val access = CodeCapabilities(enabled = true, version = 1, steering = true)

    @Test
    fun onlyTheCurrentInstructionAndAttemptGoOnTheWire() =
        runTest {
            val writes = mutableListOf<String>()
            val client =
                CodeClient { path, body ->
                    if (body == null) return@CodeClient CodeReply(200, live)

                    assertEquals("code/sessions/demo/steer", path)
                    val payload = Json.parseToJsonElement(body).jsonObject
                    assertEquals(setOf("attempt", "prompt", "requestId"), payload.keys)
                    assertEquals("run-1", payload.getValue("attempt").jsonPrimitive.content)
                    assertEquals("Check mobile", payload.getValue("prompt").jsonPrimitive.content)
                    val id = payload.getValue("requestId").jsonPrimitive.content
                    writes += UUID.fromString(id).toString()
                    val item = """{"id":"$id","prompt":"Check mobile","status":"pending","at":"2026-12-28T10:00:00Z"}"""
                    CodeReply(202, live.dropLast(1) + ""","steering":[$item]}""")
                }
            val session = client.detail("demo")
            assertFalse(session.canQueue)
            assertTrue(session.canSteer(access))
            val command = CodeCommand.Steer(session, "  Check mobile ", access)
            val result = client.submit(command)
            client.submit(command)
            assertEquals(listOf(command.requestId, command.requestId), writes)
            assertEquals("Next", result.queuedPrompt)
            assertEquals("pending", result.steering.single().status)
        }

    @Test
    fun oldServersAndIneligibleTasksCannotBeSteered() =
        runTest {
            val legacy = CodeClient { _, _ -> CodeReply(200, running) }.detail("demo")
            val current = legacy.copy(steerable = true)
            assertTrue(legacy.steering.isEmpty())
            assertFalse(current.canSteer(access.copy(steering = false)))
            assertFalse(current.canSteer(null))

            val blocked =
                listOf(
                    legacy,
                    current.copy(state = "queued"),
                    current.copy(state = "stopping"),
                    current.copy(state = "review"),
                    current.copy(attempt = " "),
                    current.copy(approval = ToolApproval("id", "Review", "now", emptyList())),
                    current.copy(routine = CodeRoutineRef("id", "Checks", "checks", "sha")),
                )
            for (session in blocked) {
                assertFalse(session.canSteer(access))
                assertTrue(runCatching { CodeCommand.Steer(session, "Check mobile", access) }.isFailure)
            }
            assertTrue(runCatching { CodeCommand.Steer(current, " ", access) }.isFailure)
            assertTrue(runCatching { CodeCommand.Steer(current, "x".repeat(4001), access) }.isFailure)
            assertEquals(4000, CodeCommand.Steer(current, "x".repeat(4000), access).prompt.length)
        }
}
