package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ReasoningEffortTest {
    private val session =
        """{"id":"demo","title":"Title","repository":"Repo","branch":"main","host":"lab","model":"m",
            "state":"review","version":4,"updatedAt":"now","reasoningEffort":"high",
            "history":[{"prompt":"Check","model":"m","reasoningEffort":"medium"}],"queuedReasoningEffort":"low"}"""

    @Test fun derivesChoicesFromOneExactModelAndNeverSubstitutesUnsupportedEffort() =
        runTest {
            val supported =
                """{"enabled":true,"version":1,"reasoningEfforts":{
                "m":["low","high","high",""," high "],"other":["medium","xhigh"]}}"""
            val client = CodeClient { path, _ -> CodeReply(200, if (path == "code/capabilities") supported else session) }
            val cap = client.capabilities()
            val task = client.detail("demo")
            assertEquals(listOf("low", "high"), cap.effortsFor("m"))
            assertEquals("medium", task.history.single().reasoningEffort)
            assertEquals("low", task.queuedReasoningEffort)
            assertEquals("high", cap.reasoningFor("m", null, task))
            assertNull(cap.reasoningFor("m", ReasoningChoice("m", "xhigh"), task))
            assertNull(cap.reasoningFor("m", ReasoningChoice("m", null), task))
            assertNull(cap.reasoningFor("other", ReasoningChoice("m", "high"), task))
            assertNull(cap.reasoningFor("legacy", null, task))
            assertNull(CodeCapabilities().reasoningFor("m", null, task))
            assertEquals("xhigh", cap.reasoningFor("other", ReasoningChoice("other", "xhigh"), task))
        }

    @Test fun postsNewFollowUpAndQueueLevelsAndDistinguishesResetFromLegacyRequests() =
        runTest {
            val writes = mutableListOf<String>()
            val client =
                CodeClient { _, body ->
                    if (body != null) writes += body
                    CodeReply(200, session)
                }
            val task = client.detail("demo")
            val running = task.copy(state = "running", attempt = "a")
            client.submit(CodeCommand.Start("demo", "Start", "m", reasoningEffort = "low"))
            client.submit(CodeCommand.Turn(task, "Review", reasoningEffort = "medium"))
            client.submit(CodeCommand.Queue(running, "Wait", "other", reasoningEffort = "xhigh"))
            client.submit(CodeCommand.Turn(task, "Default", reasoningEffort = null))
            client.submit(CodeCommand.Queue(running, "Default", reasoningEffort = null))
            client.submit(CodeCommand.Start("demo", "Legacy"))
            client.submit(CodeCommand.Turn(task.copy(reasoningEffort = null), "Legacy"))
            val payloads = writes.map { Json.parseToJsonElement(it).jsonObject }
            assertEquals(listOf("low", "medium", "xhigh"), payloads.take(3).map { it.getValue("reasoningEffort").jsonPrimitive.content })
            payloads.slice(3..4).forEach { assertEquals(JsonNull, it.getValue("reasoningEffort")) }
            payloads.takeLast(2).forEach { assertFalse("reasoningEffort" in it) }
        }
}
