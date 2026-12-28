package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationTest {
    private val access =
        CodeCapabilities(
            enabled = true,
            version = 1,
            canReview = true,
            routines = true,
            ci = true,
            targets = listOf(CodeTarget("t", "App", "develop", "Cloud")),
        )
    private val item = CodeRoutine("lint", "Lint", "t", "checks", "Run checks", "r1")
    private val scheduled = item.copy(schedule = CodeSchedule("batch", "2026-12-26T01:00:00Z", 2, 120))
    private val session =
        CodeSession("s", "Checks", "App", "develop", "Cloud", "none", "running", 2, "today", targetId = "t", github = true, pushed = "abc")

    @Test fun runOnlySendsApprovedRevisionAndStableRequestId() =
        runTest {
            val bodies = mutableSetOf<String>()
            val api =
                CodeClient { path, body ->
                    assertEquals("code/routines", path)
                    if (body == null) {
                        CodeReply(200, Json.encodeToString(RoutineList(listOf(item))))
                    } else {
                        bodies.add(body)
                        CodeReply(202, Json.encodeToString(session))
                    }
                }
            val command = CodeCommand.RunRoutine(api.routines(access).single(), access)
            repeat(2) { assertEquals(session, api.submit(command)) }
            val sent = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals(setOf("id", "requestId", "revision"), sent.keys)
            assertEquals("r1", sent.getValue("revision").jsonPrimitive.content)
            assertEquals(command.requestId, sent.getValue("requestId").jsonPrimitive.content)
        }

    @Test fun recentRunsAreBoundedUniqueAndDoNotInferChecksFromTheTaskState() {
        val rows =
            listOf("bad/path", "1", "1", "2", "3", "4", "5", "6").map {
                RoutineRun(it, "review", "2026-01-01T00:00:00Z")
            }
        val decoded = Json.decodeFromString<CodeRoutine>(Json.encodeToString(item.copy(recentRuns = rows)))
        assertEquals(listOf("1", "2", "3", "4", "5"), decoded.history.map { it.id })
        assertEquals("No check result", decoded.history.first().checkLabel)
        assertEquals("Checks failed", rows.last().copy(savedChecks = "failed").checkLabel)
        assertTrue(item.history.isEmpty())
    }

    @Test fun rejectsUnauthorizedTargetsUnknownKindsAndMissingModel() =
        runTest {
            val disabled = access.copy(routines = false)
            val api = CodeClient { _, _ -> error("No request expected") }
            assertTrue(runCatching { api.routines(disabled) }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { CodeCommand.RunRoutine(item, disabled) }.isFailure)
            for (invalid in listOf(item.copy(targetId = "other"), item.copy(kind = "push"), item.copy(kind = "review"))) {
                assertTrue(runCatching { CodeCommand.RunRoutine(invalid, access) }.isFailure)
            }
            assertEquals("t", item.copy(kind = "maintenance", model = "model").target(access)?.id)
        }

    @Test fun scheduleIsBoundedAndCancellationNamesTheExactBatch() =
        runTest {
            val bodies = mutableListOf<String>()
            val api =
                CodeClient { path, body ->
                    assertEquals("code/schedules", path)
                    bodies.add(requireNotNull(body))
                    CodeReply(200, Json.encodeToString(RoutineList(listOf(scheduled))))
                }
            for ((interval, count) in listOf(59 to 1, 10081 to 1, 60 to 0, 60 to 31)) {
                assertTrue(runCatching { ScheduleChange.create(item, access, interval, count) }.isFailure)
            }
            assertTrue(runCatching { ScheduleChange.cancel(item, access) }.isFailure)
            assertTrue(runCatching { ScheduleChange.create(scheduled, access, 60, 1) }.isFailure)
            val request = ScheduleChange.create(item, access, 60, 1)
            val updated = api.schedule(request).single()
            api.schedule(request)
            api.schedule(ScheduleChange.cancel(updated, access))
            api.schedule(ScheduleChange.create(item, access, 10080, 30))
            assertEquals(bodies[0], bodies[1])
            val create = Json.parseToJsonElement(bodies.last()).jsonObject
            assertEquals("30", create.getValue("limit").toString())
            assertEquals("10080", create.getValue("intervalMinutes").toString())
            val cancel = Json.parseToJsonElement(bodies[2]).jsonObject
            assertEquals(setOf("id", "requestId", "revision", "cancel"), cancel.keys)
            assertEquals("batch", cancel.getValue("cancel").jsonPrimitive.content)
        }

    @Test fun githubStatusIsReadOnlyAndBoundToLastPushedSha() =
        runTest {
            val status = HostedCi("abc", "pending", listOf(HostedCheck("Build", "skipped")), true)
            val api =
                CodeClient { path, body ->
                    assertEquals("code/sessions/s/ci", path)
                    assertEquals(null, body)
                    CodeReply(200, Json.encodeToString(status))
                }
            assertFalse(session.copy(github = false).canInspectCi(access))
            assertFalse(session.copy(pushed = null).canInspectCi(access))
            assertFalse(session.canInspectCi(access.copy(ci = false)))
            assertFalse(session.canInspectCi(access.copy(canReview = false)))
            assertEquals(status, api.ci(session, access))
            val stale = runCatching { api.ci(session.copy(pushed = "new"), access) }.exceptionOrNull()
            assertTrue(stale is CodeFailure && stale.conflict)
            assertEquals("Unknown", ciLabel("future"))
        }
}
