package com.gaiaframework.gaia.feature.code

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class CodeViewModelTest {
    @Before
    fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun finish() {
        Dispatchers.resetMain()
    }

    @Test
    fun chatDetailRequiresExactConversationAndSessionMembershipBeforeOpening() =
        runTest {
            var detailReads = 0
            var origin = "other"
            val task = response(1, "review")
            val model =
                model { path, _ ->
                    when (path) {
                        "code/sessions?origin=one" -> {
                            val linked = task.json.replace("\"id\"", "\"origin\":\"$origin\",\"id\"")
                            CodeReply(200, """{"sessions":[$linked]}""")
                        }
                        "code/sessions/demo" -> {
                            detailReads++
                            task
                        }
                        else -> error(path)
                    }
                }
            model.refresh(requested = "demo", origin = "one")
            assertNull(model.state.value.detail)
            assertEquals(0, detailReads)
            origin = "one"
            model.refresh(requested = "absent", origin = "one")
            assertNull(model.state.value.detail)
            model.refresh(requested = "demo", origin = "one")
            assertEquals(
                "demo",
                model.state.value.detail
                    ?.id,
            )
            assertTrue(model.state.value.showComposer)
            origin = "revoked"
            model.recheckLinked("one", "demo")
            assertEquals(1, detailReads)
            assertNull(model.state.value.detail)
        }

    @Test
    fun branchFollowsTheSelectedRepositoryAndNeverUsesItsBase() =
        runTest {
            var sent: String? = null
            val client =
                CodeClient { path, body ->
                    when (path) {
                        "code/capabilities" ->
                            CodeReply(
                                200,
                                """{"enabled":true,"version":1,"canCreate":true,"customBranches":true,
                                "targets":[{"id":"managed","name":"Calendar","branch":"develop","host":"Runner"},
                                {"id":"disk","name":"Calendar","branch":"main","host":"Local Agent","local":true}]}""",
                            )
                        "code/sessions" ->
                            if (body == null) {
                                CodeReply(200, """{"sessions":[]}""")
                            } else {
                                sent = body
                                CodeReply(409, "")
                            }
                        else -> error(path)
                    }
                }
            val model = CodeViewModel(client)
            model.enter()
            model.compose()
            model.draft("Task", branchName = "develop")
            model.send()
            assertNull(sent)
            model.draft(targetId = "disk")
            assertNull(model.state.value.requestedBranch)
            model.draft(branchName = "feature/calendar")
            model.send()
            assertTrue(requireNotNull(sent).contains(""""branchName":"feature/calendar""""))
        }

    @Test
    fun routineConflictsRequireFreshApprovalAndGrantLossClearsChoices() =
        runTest {
            var enabled = true
            var starts = 0
            val client =
                CodeClient { path, body ->
                    when (path) {
                        "code/capabilities" ->
                            CodeReply(
                                200,
                                """{"enabled":true,"version":1,"routines":$enabled,
                "targets":[{"id":"calendar","name":"Calendar","branch":"develop","host":"Runner"}]}""",
                            )
                        "code/sessions" -> CodeReply(200, """{"sessions":[]}""")
                        "code/routines" ->
                            if (body == null) {
                                CodeReply(
                                    200,
                                    """{"routines":[{"id":"daily","revision":"r1","kind":"checks","targetId":"calendar",
                    "name":"Daily","prompt":"Run tests"}]}""",
                                )
                            } else {
                                starts++
                                CodeReply(409, "")
                            }
                        else -> error(path)
                    }
                }
            val model = CodeViewModel(client)
            model.enter()
            model.catalog(true)
            val first = requireNotNull(model.state.value.catalog).single()
            model.runRoutine(first)
            model.retry()
            assertEquals(1, starts)
            assertNull(model.state.value.catalog)
            model.catalog(true)
            enabled = false
            model.discover()
            assertNull(model.state.value.catalog)
            model.runRoutine(first)
            assertEquals(1, starts)
        }

    @Test
    fun alertChecksMembershipAndCannotDiscardDraft() =
        runTest {
            var details = 0
            val vm =
                model { path, body ->
                    assertNull(body)
                    assertEquals("code/sessions/demo", path)
                    details++
                    response(2, "review")
                }
            vm.refresh(requested = "another")
            assertNull(vm.state.value.detail)
            assertEquals("Session unavailable for this account.", vm.state.value.error)
            vm.refresh(requested = "demo")
            assertEquals(
                "demo",
                vm.state.value.detail
                    ?.id,
            )
            vm.draft("Unsent")
            vm.refresh(requested = "another")
            assertEquals("Unsent", vm.state.value.draft)
            assertEquals(1, details)
        }

    @Test
    fun discoveryIsOptionalAndDoesNotFetchContent() =
        runTest {
            val api =
                CodeClient { path, _ ->
                    assertEquals("code/capabilities", path)
                    throw IOException()
                }
            val model = CodeViewModel(api)
            model.enter()
            assertFalse(model.state.value.enabled)
        }

    @Test
    fun uncertainDeliveryKeepsKeyAndRejectsDuplicateSubmission() =
        runTest {
            val requests = mutableListOf<String>()
            val model =
                model { _, body ->
                    requests += requireNotNull(body)
                    if (requests.size == 1) throw IOException("Lost reply")
                    response(1, "running")
                }
            model.enter()
            model.compose()
            model.draft("Fix timezone")
            model.send()
            model.send()
            assertTrue(model.state.value.locked)
            assertEquals(1, requests.size)
            model.retry()
            assertEquals(2, requests.size)
            assertEquals(requests.first(), requests.last())
            assertEquals(
                "running",
                model.state.value.detail
                    ?.state,
            )
            assertEquals("", model.state.value.draft)
        }

    @Test
    fun stopWinsOverLatePollAndRevocationClearsReview() =
        runTest {
            val poll = CompletableDeferred<CodeReply>()
            var reads = 0
            val model =
                model { path, _ ->
                    when {
                        path.endsWith("stop") -> response(4, "stopped")
                        ++reads == 1 -> response(2, "running")
                        reads == 2 -> poll.await()
                        else -> CodeReply(403, "")
                    }
                }
            model.enter()
            model.open("demo")
            val pending = launch(Dispatchers.Main.immediate) { model.poll() }
            model.stop()
            poll.complete(response(3, "running"))
            pending.join()
            assertEquals(
                "stopped",
                model.state.value.detail
                    ?.state,
            )
            model.refresh()
            assertNull(model.state.value.detail)
            assertTrue(
                model.state.value.sessions
                    .isEmpty(),
            )
            assertFalse(model.state.value.enabled)
        }

    @Test
    fun conflictReloadsAuthoritativeSnapshotWithoutReplayingDecision() =
        runTest {
            var writes = 0
            val model =
                model { _, body ->
                    if (body != null) {
                        writes++
                        CodeReply(409, "")
                    } else if (writes > 0) {
                        response(3, "review")
                    } else {
                        response(2, "running")
                    }
                }
            model.enter()
            model.open("demo")
            model.stop()
            model.retry()
            assertEquals(1, writes)
            assertEquals(
                "review",
                model.state.value.detail
                    ?.state,
            )
            assertTrue(model.state.value.error != null)
        }

    @Test
    fun revokingReviewRemovesTaskHistoryCheckpointsAndEvidence() =
        runTest {
            var review = true
            val item =
                """{"id":"demo","title":"Fix","repository":"Calendar","branch":"develop","host":"Runner",
                 "model":"test","state":"review","version":2,"updatedAt":"today","checkpoints":["checkpoint"],
                 "debugEvidence":[{"revision":"tree","label":"After","jpeg":"test"}],
                 "pullRequest":"https://example.test/pull/1","commitRevision":"tree","queuedPrompt":"Private",
                 "queuedAttachments":[{"id":"a","name":"recording.wav","mimeType":"audio/wav","size":4}],
                 "question":{"id":"q","text":"Which file?"},"approval":{"id":"d","summary":"Review","createdAt":"today","tools":[]},
                 "steering":[{"id":"b","prompt":"Do more","status":"applied","at":"now"}],
                 "browserActivity":{"target":"Chrome","controller":"user","title":"Private tab","count":3},
                 "historyStart":12,"historyTotal":13,"history":[{"prompt":"Run checks","summary":"Checks passed"}]}"""
            val api =
                CodeClient { path, _ ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, """{"enabled":true,"version":1,"canReview":$review}""")
                        "code/sessions" -> CodeReply(200, """{"sessions":[$item]}""")
                        else -> CodeReply(200, item)
                    }
                }
            val model = CodeViewModel(api)
            model.enter()
            assertTrue(
                model.state.value.sessions
                    .single()
                    .history
                    .isEmpty(),
            )
            model.open("demo")
            val snapshot = model.state.value
            val current = requireNotNull(snapshot.detail)
            val summary = snapshot.sessions.single()
            assertTrue(summary.debugEvidence.isEmpty())
            assertTrue(summary.queuedAttachments.isEmpty() && summary.steering.isEmpty())
            assertNull(summary.browserActivity)
            assertEquals("Private tab", current.browserActivity?.title)
            assertEquals("recording.wav", current.queuedAttachments.single().name)
            assertEquals("Checks passed", current.history.single().summary)
            assertEquals("After", current.debugEvidence.single().label)
            review = false
            model.discover()
            val hidden = requireNotNull(model.state.value.detail)
            assertTrue(hidden.history.isEmpty() && hidden.checkpoints.isEmpty())
            assertTrue(hidden.debugEvidence.isEmpty())
            assertNull(hidden.pullRequest)
            assertNull(hidden.commitRevision)
            assertNull(hidden.queuedPrompt)
            assertTrue(hidden.queuedAttachments.isEmpty() && hidden.steering.isEmpty())
            assertNull(hidden.browserActivity)
            assertNull(hidden.approval)
            assertNull(hidden.question)
            assertEquals(0, hidden.turnCount)
        }

    @Test
    fun followUpRevalidatesChoiceAndPreservesBrowsingThroughRefresh() =
        runTest {
            var allow = true
            val sent = mutableListOf<String>()
            val model =
                CodeViewModel(
                    CodeClient { path, body ->
                        when {
                            path == "code/capabilities" ->
                                CodeReply(
                                    200,
                                    """{"enabled":true,"version":1,"models":["test","other"],"turnModels":$allow,
                                        "reasoningEfforts":{"other":["low","high"]}}""",
                                )
                            path == "code/sessions" -> CodeReply(200, """{"sessions":[${response(1,"review").json}]}""")
                            body != null -> {
                                sent += body
                                response(2, "review")
                            }
                            else -> response(1, "review")
                        }
                    },
                )
            model.enter()
            model.browser = com.gaiaframework.code.SessionBrowser("Calendar")
            model.open("demo")
            model.draft("Recheck", chosenModel = "other")
            model.chooseReasoning("xhigh")
            assertNull(model.state.value.reasoningEffort)
            model.chooseReasoning("high")
            model.refresh()
            assertEquals("high", model.state.value.reasoningEffort)
            assertEquals("other", model.state.value.chosenModel)
            assertEquals("Recheck", model.state.value.draft)
            allow = false
            model.refresh()
            assertNull(model.state.value.chosenModel)
            assertNull(model.state.value.reasoningEffort)
            model.send()
            assertFalse(sent.single().contains("model"))
            assertFalse(sent.single().contains("reasoningEffort"))
            model.back()
            assertEquals("Calendar", model.state.value.browser.query)
        }

    @Test
    fun appliesReasoningToNewTasksAndResetsWhenReturningToModelDefault() =
        runTest {
            val sent = mutableListOf<String>()
            val capabilities =
                """{"version":1,"enabled":true,"canCreate":true,"models":["test"],"model":"test",
                    "targets":[{"id":"demo","name":"Calendar","branch":"main","host":"lab"}],
                    "reasoningEfforts":{"test":["medium","xhigh"]}}"""
            val client =
                CodeClient { path, body ->
                    when {
                        path == "code/capabilities" -> CodeReply(200, capabilities)
                        body == null -> CodeReply(200, """{"sessions":[]}""")
                        else -> {
                            sent += body
                            val task = response(sent.size, "review").json.dropLast(1)
                            CodeReply(202, task + ""","reasoningEffort":"xhigh"}""")
                        }
                    }
                }
            val model = CodeViewModel(client)
            model.enter()
            model.compose()
            model.draft("Create")
            model.chooseReasoning("xhigh")
            model.send()
            assertTrue(sent.single().contains(""""reasoningEffort":"xhigh""""))
            assertEquals("xhigh", model.state.value.reasoningEffort)
            model.chooseReasoning(null)
            model.draft("Reset")
            model.send()
            assertTrue(sent.last().contains(""""reasoningEffort":null"""))
        }

    @Test
    fun aLostPollReconnectsWithoutReplayingTheDraft() =
        runTest {
            var calls = 0
            val model =
                model { path, body ->
                    assertNull(body)
                    assertEquals("code/sessions/demo", path)
                    if (++calls == 2) CodeReply(503, "") else response(calls, "running")
                }
            model.enter()
            model.open("demo")
            model.poll()
            assertTrue(model.state.value.reconnecting)
            assertTrue(model.state.value.pollable)
            model.poll()
            assertFalse(model.state.value.reconnecting)
            assertEquals(3L, requireNotNull(model.state.value.detail).version)
        }

    @Test
    fun chatKeepsItsSessionAndRequiresChoosingARepository() =
        runTest {
            var prompts = 0
            val client =
                CodeClient { path, body ->
                    when {
                        path == "code/capabilities" ->
                            CodeReply(
                                200,
                                """{"enabled":true,"version":1,"canCreate":true,"repositoryOptional":true,
                                  "targets":[{"id":"demo","name":"Calendar","branch":"main","host":"lab"}]}""",
                            )
                        body == null -> CodeReply(200, """{"sessions":[]}""")
                        ++prompts < 3 -> {
                            assertFalse(body.contains("targetId"))
                            CodeReply(
                                202,
                                """{"id":"demo","title":"Chat","repository":"Chat","branch":"","host":"GAIA","model":"m",
                                    "targetId":"@chat","chatOnly":true,"state":"review","version":$prompts,"updatedAt":"now"}""",
                            )
                        }
                        else -> {
                            assertTrue(body.contains(""""targetId":"demo""""))
                            CodeReply(
                                202,
                                """{"id":"demo","title":"Calendar","repository":"Calendar","branch":"main","host":"lab","model":"m",
                                    "targetId":"demo","state":"running","version":3,"updatedAt":"now"}""",
                            )
                        }
                    }
                }
            val model = CodeViewModel(client)
            model.enter()
            model.compose()
            model.draft("Start")
            model.send()
            assertTrue(model.state.value.chatting)
            model.draft("More")
            model.send()
            assertTrue(model.state.value.chatting)
            model.draft("Attach", targetId = "demo")
            model.send()
            assertFalse(model.state.value.chatting)
            assertEquals("demo", requireNotNull(model.state.value.detail).targetId)
        }

    private fun model(serve: suspend (String, String?) -> CodeReply): CodeViewModel {
        val api =
            CodeClient { path, body ->
                when {
                    path == "code/capabilities" ->
                        CodeReply(
                            200,
                            """{"enabled":true,"version":1,"canCreate":true,
                    "targets":[{"id":"calendar","name":"Calendar","branch":"develop","host":"Runner"}]}""",
                        )
                    path == "code/sessions" && body == null -> CodeReply(200, """{"sessions":[${response(1, "running").json}]}""")
                    else -> serve(path, body)
                }
            }
        return CodeViewModel(api)
    }

    private fun response(
        version: Int,
        state: String,
    ) = CodeReply(
        200,
        """{"id":"demo","title":"Fix","repository":"Calendar","branch":"develop","host":"Runner",
        "model":"test","state":"$state","version":$version,"updatedAt":"today"}""",
    )
}
