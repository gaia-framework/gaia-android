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

class RunActivityTest {
    private val task =
        """{"id":"demo","title":"Title","repository":"Demo","branch":"main","host":"lab","model":"model",
            "state":"running","version":4,"updatedAt":"now","attempt":"run-1",
            "history":[{"prompt":"Legacy"},{"prompt":"Inspect","activity":{
                "id":"id","status":"running","startedAt":"2026-12-25T12:00:00Z","inputTokens":70,
                "entries":[{"kind":"tool","text":"Read tests","at":"2026-12-25T12:01:02Z"}]}}]}"""

    @Test fun activityIsOptionalAndUsageIsOnlyReportedWhenProvided() =
        runTest {
            val client = CodeClient { _, _ -> CodeReply(200, task) }
            val turns = client.detail("demo").history
            assertNull(turns.first().activity)
            val run = requireNotNull(turns.last().activity)
            assertEquals("Read tests", run.entries.single().text)
            assertEquals(70L, run.inputTokens)
            assertNull(run.outputTokens)
            assertNull(run.finishedAt)
            assertNull(run.context)
            assertFalse(run.entries.single().hasDetail)
        }

    @Test fun detailReadsOnlyAnAdvertisedActivityInTheSession() =
        runTest {
            val id = "1d11ac6e-05e8-4a81-ab94-821bb16c8530"
            val context = """"context":{"inputTokens":15,"windowTokens":100,"usableTokens":80,
                "reservedOutputTokens":20,"accuracy":"estimated","at":"now"},"entries":"""
            val tool = """"operation":"edit","id":"$id","path":"a.ts","state":"completed","additions":2,"deletions":1,"hasDetail":true"""
            val activity = task.replace(""""entries":""", context).replace(""""text":"Read tests"""", tool + ""","text":"Edited"""")
            var calls = 0
            val client =
                CodeClient { path, body ->
                    assertNull(body)
                    calls++
                    when (path) {
                        "code/sessions/demo" -> CodeReply(200, activity)
                        "code/sessions/demo/activity/$id" -> CodeReply(200, """{"patch":"@@","truncated":true}""")
                        else -> error("Unexpected request")
                    }
                }
            val session = client.detail("demo")
            val run = requireNotNull(session.history.last().activity)
            assertEquals(15L, run.context?.inputTokens)
            assertEquals(70L, run.inputTokens)
            val entry = run.entries.single()
            assertEquals(2, entry.additions)
            assertEquals(1, calls)
            val result = client.activityDetail(session, entry)
            assertEquals("@@", result.patch)
            assertTrue(result.truncated)
            assertNull(result.output)
            assertTrue(runCatching { client.activityDetail(session, entry.copy(id = "../other")) }.isFailure)
            assertTrue(runCatching { client.activityDetail(session, entry.copy(hasDetail = false)) }.isFailure)
            assertTrue(runCatching { client.activityDetail(session.copy(history = emptyList()), entry) }.isFailure)
            assertEquals(2, calls)
        }

    @Test fun queueAndStopBindToTheActiveAttempt() =
        runTest {
            val writes = mutableListOf<String>()
            val client =
                CodeClient { path, body ->
                    if (body != null) {
                        writes.add(path)
                        val payload = Json.parseToJsonElement(body).jsonObject
                        assertEquals("run-1", payload["attempt"]?.jsonPrimitive?.content)
                        if (path.endsWith("/queue")) {
                            assertEquals("Check it", payload["prompt"]?.jsonPrimitive?.content)
                            assertEquals("other", payload["model"]?.jsonPrimitive?.content)
                            assertFalse("allowDebug" in payload)
                        }
                    }
                    CodeReply(200, task)
                }
            val session = client.detail("demo")
            assertFalse(session.copy(attempt = null).canQueue)
            assertFalse(session.copy(state = "review").canQueue)
            val full = session.copy(queuedPrompt = "Existing prompt")
            assertTrue(runCatching { client.submit(CodeCommand.Queue(full, "Wait")) }.isFailure)
            client.submit(CodeCommand.Queue(session, " Check it ", "other"))
            client.submit(CodeCommand.Stop(session))
            assertEquals(listOf("code/sessions/demo/queue", "code/sessions/demo/stop"), writes)
        }
}
