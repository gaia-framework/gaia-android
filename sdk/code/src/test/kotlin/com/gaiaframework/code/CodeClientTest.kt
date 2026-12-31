package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeClientTest {
    @Test
    fun isolatedDebuggingIsExplicitAndOnlyAppliesToOneImmediateTurn() =
        runTest {
            val bodies = mutableListOf<String>()
            val base = snapshot(1, "review")
            val response = base.dropLast(1) + ""","debugEvidence":[{"label":"Before","revision":"sha","jpeg":"jpeg"}]}"""
            val api =
                CodeClient { _, body ->
                    bodies += requireNotNull(body)
                    CodeReply(200, response)
                }
            val session = api.submit(CodeCommand.Start("lab", "Fix", allowDebug = true))
            assertEquals("Before", session.debugEvidence.single().label)
            api.submit(CodeCommand.Turn(session, "Verify"))
            api.submit(CodeCommand.Turn(session, "Investigate", allowDebug = true))
            assertTrue(bodies[0].contains(""""allowDebug":true"""))
            assertFalse(bodies[1].contains("allowDebug"))
            assertTrue(bodies[2].contains(""""allowDebug":true"""))
            val queued = CodeCommand.Turn(session.copy(queuedPrompt = "next"), "Wait", allowDebug = true)
            assertTrue(runCatching { api.submit(queued) }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(3, bodies.size)
        }

    @Test
    fun linkedChecksCarryOnlyBoundReviewRequestIds() =
        runTest {
            val session = CodeClient { _, _ -> CodeReply(200, snapshot(1, "review")) }.detail("a b")
            val review = session.copy(review = CodeReview("rev", "diff"))
            val access = CodeCapabilities(enabled = true, version = 1, canReview = true, actions = setOf("rerun"))
            val decision = CodeDecision(review, CodeAction.RERUN, access)
            val saved = LinkedCheck(review.id, review.version, "rev", "original")
            assertEquals("original", CodeCommand.Review(decision, saved).requestId)
            assertTrue(runCatching { CodeCommand.Review(decision, saved.copy(version = 2)) }.isFailure)
            assertTrue(runCatching { CodeCommand.Review(decision, saved.copy(revision = "old")) }.isFailure)
            assertTrue(runCatching { CodeCommand.Review(decision, saved.copy(sessionId = "other")) }.isFailure)
            assertTrue(runCatching { ProjectChange.LinkChecks("a", "a") }.isFailure)
            assertEquals(
                """{"version":7,"action":"linkChecks","sessionIds":["a","b"]}""",
                ProjectChange.LinkChecks("a", "b").payload(7),
            )
            assertEquals("""{"version":8,"action":"unlinkChecks"}""", ProjectChange.UnlinkChecks.payload(8))
        }

    @Test
    fun routineAndQueueFlagsAreOptionalOnOlderHosts() =
        runTest {
            val legacy = snapshot(1, "review")
            val routine = """{"id":"a","name":"Inspect","kind":"review","revision":"v1"}"""
            var response = legacy.dropLast(1) + ""","routine":$routine,"queuedPrompt":"next"}"""
            val api = CodeClient { _, _ -> CodeReply(200, response) }
            val current = api.detail("a b")
            assertEquals("a", current.routine?.id)
            assertEquals("next", current.queuedPrompt)
            response = legacy
            val older = api.detail("a b")
            assertTrue(older.routine == null && older.queuedPrompt == null)
        }

    @Test
    fun unsupportedOrMissingCapabilityNeverEnablesCode() =
        runTest {
            for (status in listOf(200, 401, 403, 404)) {
                val api = CodeClient { _, _ -> CodeReply(status, """{"enabled":true,"version":2,"canCreate":true}""") }
                assertFalse(api.capabilities().supported)
            }
        }

    @Test
    fun latestVersionWinsAndFutureStatesAreReadOnly() =
        runTest {
            val api =
                CodeClient { _, _ ->
                    CodeReply(200, """{"sessions":[${snapshot(3, "future")},${snapshot(1)},${snapshot(1)}]}""")
                }
            val latest = api.sessions().single()
            assertEquals(3L, latest.version)
            assertFalse(latest.stoppable || latest.resumable)
            assertTrue(runCatching { api.submit(CodeCommand.Stop(latest)) }.exceptionOrNull() is IllegalArgumentException)
        }

    @Test
    fun taskAcknowledgementsCannotSwitchOrDropAKnownTarget() =
        runTest {
            val legacy = snapshot(2, "review")
            var response = legacy.dropLast(1) + ""","targetId":"other"}"""
            val client = CodeClient { _, _ -> CodeReply(200, response) }
            val session = client.detail("a b").copy(targetId = "lab")
            val create = CodeCommand.Start("lab", "Start")
            val followUp = CodeCommand.Turn(session, "Continue")

            for (command in listOf(create, followUp)) {
                val error = runCatching { client.submit(command) }.exceptionOrNull() as CodeFailure
                assertTrue(error.conflict)
            }
            response = legacy
            assertEquals(null, client.submit(create).targetId)
            val dropped = runCatching { client.submit(followUp) }.exceptionOrNull() as CodeFailure
            assertTrue(dropped.conflict)
        }

    @Test
    fun taskStartMustConfirmTheRequestedBaseAndReturnAWorkspace() =
        runTest {
            val base = snapshot(1).dropLast(1) + ""","targetId":"lab""""
            val accepted = """$base,"baseBranch":"develop"}"""
            var response = accepted
            val client = CodeClient { _, _ -> CodeReply(200, response) }
            val start = CodeCommand.Start("lab", "Start", baseBranch = "develop")
            assertEquals("develop", client.submit(start).baseBranch)
            val wrongBase = """$base,"baseBranch":"main"}"""
            val chat = """$base,"chatOnly":true,"baseBranch":"develop"}"""
            for (invalid in listOf(wrongBase, chat, "$base}")) {
                response = invalid
                val error = runCatching { client.submit(start) }.exceptionOrNull()
                assertTrue(error is CodeFailure && error.conflict)
            }
        }

    @Test
    fun stopRetryReusesBodyAndChecksVersion() =
        runTest {
            val bodies = mutableListOf<String>()
            val api =
                CodeClient { path, body ->
                    if (body == null) return@CodeClient CodeReply(200, snapshot(2))
                    assertEquals("code/sessions/a%20b/stop", path)
                    bodies.add(body)
                    if (bodies.size == 1) CodeReply(200, snapshot(1)) else CodeReply(202, snapshot(3, "stopped"))
                }
            val stop = CodeCommand.Stop(api.detail("a b"))
            val failure = runCatching { api.submit(stop) }.exceptionOrNull() as CodeFailure
            assertTrue(failure.conflict)
            assertEquals("stopped", api.submit(stop).state)
            assertEquals(bodies.first(), bodies.last())
            assertEquals("""{"requestId":"${stop.requestId}","version":2}""", bodies.first())
        }

    @Test
    fun stopResolvesTruncatedRepliesWithoutRetargetingNewWork() =
        runTest {
            var current = snapshot(3).dropLast(1) + ""","attempt":"first"}"""
            var writes = 0
            val client =
                CodeClient { _, body ->
                    if (body == null) return@CodeClient CodeReply(200, current)
                    writes++
                    current = snapshot(4).dropLast(1) + ""","attempt":"next"}"""
                    CodeReply(202, "{")
                }
            val first = client.detail("a b")
            val next = client.stopAndRefresh(CodeCommand.Stop(first))
            assertEquals("next", next.attempt)
            assertFalse(next.sameWorkAs(first))
            assertEquals(1, writes)
        }

    @Test
    fun denyBeforeTransportOnUnsafeIdAndRejectMismatchedDetails() =
        runTest {
            var calls = 0
            val api =
                CodeClient { _, _ ->
                    calls++
                    CodeReply(200, snapshot(2))
                }
            for (id in listOf("..", "../other", "a/b", "a\\b", "", "other")) {
                assertTrue(runCatching { api.detail(id) }.isFailure)
            }
            assertEquals(1, calls)
            val denied = CodeClient { _, _ -> CodeReply(403, "discard me") }
            val failure = runCatching { denied.detail("a") }.exceptionOrNull() as CodeFailure
            assertTrue(failure.denied)
            assertFalse(failure.message.orEmpty().contains("discard"))
        }

    @Test
    fun runningTaskCanOmitTheAssistantSummaryUntilCompletion() =
        runTest {
            val pending = snapshot(1).dropLast(1) + ""","history":[{"prompt":"Inspect"}],"comments":[],"checkpoints":[]}"""
            val session = CodeClient { _, _ -> CodeReply(202, pending) }.submit(CodeCommand.Start("lab", "Inspect"))
            assertTrue(session.active)
            assertEquals("Inspect", session.history.single().prompt)
            assertEquals("", session.history.single().summary)
            assertEquals(null, session.review)
        }

    @Test
    fun turnModelsNeedAnExplicitCapabilityAndDistinctOptions() =
        runTest {
            val caps =
                CodeClient { _, _ ->
                    CodeReply(200, """{"enabled":true,"version":1,"models":["first","second"],"turnModels":true}""")
                }.capabilities()
            assertEquals("second", caps.turnModel("second"))
            assertEquals(null, caps.turnModel("other"))
            assertEquals(null, caps.copy(turnModels = false).turnModel("second"))
            assertFalse(caps.copy(models = listOf("first", "first")).canChooseTurnModel)
        }

    @Test
    fun followUpRetainsServerHistoryAndOmitsUnsetModel() =
        runTest {
            val sent = mutableListOf<String>()
            val api =
                CodeClient { path, body ->
                    if (body == null) return@CodeClient CodeReply(200, snapshot(2, "review"))
                    assertEquals("code/sessions/a%20b/turns", path)
                    sent.add(body)
                    val history = ""","history":[{"prompt":"Start"},{"prompt":"Inspect","model":"second"}]}"""
                    CodeReply(202, snapshot(3).dropLast(1) + history)
                }
            val s = api.detail("a b")
            api.submit(CodeCommand.Turn(s, "Inspect"))
            val result = api.submit(CodeCommand.Turn(s, "Inspect", "second"))
            assertFalse(sent.first().contains("model"))
            assertTrue(sent.last().contains(""""model":"second""""))
            assertTrue(sent.last().contains(""""version":2"""))
            assertEquals(listOf(null, "second"), result.history.map { it.model })
        }

    @Test
    fun browsingPreservesOrderAndGroupsTasksOnceEvenWhenProjectsChange() =
        runTest {
            val s = CodeClient { _, _ -> CodeReply(200, snapshot(2, "review")) }.detail("a b")
            val sessions = listOf("p", "a", "b", "c", "d").map { s.copy(id = it) }
            val catalog =
                CodeProjects(
                    1,
                    listOf(CodeProject("one", "One", false), CodeProject("two", "Two", true)),
                    listOf(
                        Membership("p", true, "one"),
                        Membership("a", false, "one"),
                        Membership("b", false, "two"),
                        Membership("c", false, "deleted"),
                        Membership("d", false, null, 2),
                    ),
                )
            val groups = SessionBrowser(query = "test").groups(sessions, catalog, true)
            assertEquals(listOf("Pinned", "Two", "One", "Unassigned"), groups.map { it.title })
            assertEquals(listOf("p", "b", "a", "c"), groups.flatMap { it.sessions }.map { it.id })
            val archived = SessionBrowser(archived = true).groups(sessions, catalog, true)
            assertEquals(
                "d",
                archived
                    .single()
                    .sessions
                    .single()
                    .id,
            )
            assertEquals(sessions, sessions.withSnapshot(sessions.last()))
            assertEquals("d", sessions.withSnapshot(sessions.last().copy(version = 3)).first().id)
        }

    @Test
    fun freshnessChecksOnlyLocalReviewsAndRejectsMismatchedVersions() =
        runTest {
            var reads = 0
            var reply = CodeReply(200, """{"current":true,"version":4}""")
            val api =
                CodeClient { path, _ ->
                    assertEquals("code/sessions/demo/freshness", path)
                    reads++
                    reply
                }
            val task =
                CodeSession(
                    "demo",
                    "t",
                    "repo",
                    "branch",
                    "pc",
                    "model",
                    "review",
                    4,
                    "now",
                    review = CodeReview("rev", ""),
                    targetId = "l",
                )
            val local = CodeTarget("l", "name", "branch", "host", local = true)
            val access = CodeCapabilities(canReview = true, worktreeStatus = true, targets = listOf(local))
            assertEquals(Checkout.CURRENT, api.checkout(task, access.copy(worktreeStatus = false)))
            assertEquals(Checkout.CURRENT, api.checkout(task, access.copy(targets = listOf(local.copy(local = false)))))
            assertEquals(Checkout.CURRENT, api.checkout(task.copy(state = "running"), access))
            assertEquals(0, reads)
            assertEquals(Checkout.CURRENT, api.checkout(task, access))
            assertEquals(Checkout.UNVERIFIED, api.checkout(task.copy(version = 5), access))
            reply = CodeReply(200, """{"current":false,"version":4}""")
            assertEquals(Checkout.CHANGED, api.checkout(task, access))
            assertTrue(Checkout.CHANGED.allows(CodeAction.RERUN))
            assertFalse(Checkout.CHANGED.allows(CodeAction.COMMIT))
            reply = CodeReply(503, "")
            assertEquals(Checkout.OFFLINE, api.checkout(task, access))
            assertFalse(Checkout.OFFLINE.allows(CodeAction.RERUN))
            reply = CodeReply(403, "")
            assertTrue(runCatching { api.checkout(task, access) }.exceptionOrNull() is CodeFailure)
        }

    private fun snapshot(
        version: Int,
        state: String = "running",
    ) = """{"id":"a b","title":"Fix","repository":"Calendar","branch":"develop","host":"Runner",
        "model":"test","state":"$state","version":$version,"updatedAt":"today","futureField":{}}"""
}
