package com.gaiaframework.gaia

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.domain.voice.VoiceCallReview
import com.gaiaframework.gaia.core.domain.voice.VoiceSessionHistory
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.ui.voice.LocalVoiceSubagentInspector
import com.gaiaframework.gaia.feature.chats.SubagentsViewModel
import com.gaiaframework.gaia.feature.chats.VoiceHistoryDialog
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in canonical Live acceptance. Synthetic saved calls never start audio or a provider. */
@RunWith(AndroidJUnit4::class)
class NativeVoiceSubagentsAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun savedCallSummaryOpensActivityBeforeTheExactChildInspector() {
        val parent =
            com.gaiaframework.gaia.core.model
                .Run("parent", "saved-chat", com.gaiaframework.gaia.core.model.RunStatus.RUNNING)
        val worker =
            com.gaiaframework.gaia.core.model.Subagent(
                "worker",
                parent.id,
                parent.id,
                "child-chat",
                "open",
                1,
                currentRunId = "child",
                currentRunStatus = "running",
                currentRunStatusDetail = "waiting_for_approval",
            )
        val review =
            com.gaiaframework.gaia.core.domain.voice.VoiceReviewState(
                tasks =
                    listOf(
                        com.gaiaframework.gaia.core.model
                            .RunRecovery(parent, 1, emptyList(), null),
                    ),
                subagents =
                    mapOf(
                        parent.id to
                            com.gaiaframework.gaia.core.domain.voice
                                .VoiceSubagentActivity(listOf(worker)),
                    ),
            )
        var inspected: com.gaiaframework.gaia.core.ui.voice.VoiceSubagentInspection? = null
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalVoiceSubagentInspector provides { request, done ->
                        androidx.compose.runtime.SideEffect { inspected = request }
                        androidx.compose.material3.TextButton(onClick = done) { androidx.compose.material3.Text("Return from child") }
                    },
                ) {
                    VoiceHistoryDialog(
                        com.gaiaframework.gaia.core.model.VoiceSessionState(
                            live = true,
                            sessionId = "saved-call",
                            conversationId = "saved-chat",
                            taskRunIds = listOf(parent.id),
                        ),
                        review,
                        {},
                        {},
                    )
                }
            }
        }
        compose.onNodeWithTag("voice.subagents:${parent.id}").assertDoesNotExist()
        openChildInspector(parent.id)
        compose.runOnIdle {
            assertEquals(
                com.gaiaframework.gaia.core.ui.voice
                    .VoiceSubagentInspection("saved-call", "saved-chat", parent.id),
                inspected,
            )
        }
        compose.onNodeWithText("Return from child").performClick()
        compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
    }

    @Test
    fun savedAcceptedTaskInspectsChildApprovalsAndReturnsToSameActivity() {
        val arguments = InstrumentationRegistry.getArguments()
        val resume = arguments.getString("nativeVoiceResumeAcceptedBridge")
        val bridge = resume ?: arguments.getString("nativeVoiceSavedBridge")
        val conversation = arguments.getString("nativeVoiceConversation")
        val sessionId = arguments.getString("nativeVoiceSavedSession")
        assumeTrue("Explicit canonical synthetic saved-call fixture required", bridge != null && conversation != null && sessionId != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val fixture = runBlocking { NativeVoiceLiveFixture.create(instrumentation.targetContext, checkNotNull(bridge)) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val history =
            VoiceSessionHistory(
                fixture.voices,
                VoiceCallReview(
                    fixture.runs,
                    fixture.media,
                    fixture.conversations,
                    NativeVoiceApprovalDecisions(),
                    fixture.voices,
                    fixture.subagents,
                ),
            )
        val store = ViewModelStore()
        lateinit var children: SubagentsViewModel
        instrumentation.runOnMainSync {
            children = fixture.subagentsViewModel()
            store.put("saved-live-children", children)
            history.bind(scope)
            history.open(scope, checkNotNull(sessionId), checkNotNull(conversation))
        }
        compose.setContent {
            MaterialTheme {
                val visible by history.visible.collectAsStateWithLifecycle()
                val session by history.state.collectAsStateWithLifecycle()
                val review by history.reviewState.collectAsStateWithLifecycle()
                CompositionLocalProvider(
                    LocalVoiceSubagentInspector provides { request, done ->
                        NativeVoiceSubagentInspector(request, done, viewModel = children)
                    },
                ) {
                    if (visible) VoiceHistoryDialog(session, review, { history.act(scope, it) }, history::close)
                }
            }
        }
        try {
            if (resume != null) {
                val deadline = NativeVoiceAcceptanceDeadline()
                val parent = checkNotNull(arguments.getString("nativeVoiceAcceptedParent"))
                val approved =
                    awaitCompletedChildren(fixture, children, deadline, history.reviewState, saved = true, expectedParent = parent)
                compose.waitUntil(deadline.remaining(20_000)) {
                    history.reviewState.value.tasks.any {
                        it.run.id == parent &&
                            it.run.status == com.gaiaframework.gaia.core.model.RunStatus.COMPLETED
                    }
                }
                val workers =
                    history.reviewState.value.subagents
                        .getValue(parent)
                        .workers
                assertTrue(NativeVoiceSubagentApproval.complete(workers))
                openChildInspector(parent, saved = true)
                selectChild(children, workers.first().id, deadline)
                compose.waitUntil(deadline.remaining(10_000)) {
                    children.state.value.messages
                        .isNotEmpty()
                }
                capture("saved-ended-work-recovered")
                compose.onNodeWithText("Done").performClick()
                compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
                assertEquals(0, fixture.connection.socketStarts["/live"]?.get() ?: 0)
                runBlocking {
                    fixture.report(
                        checkNotNull(bridge),
                        JSONObject()
                            .put("status", "passed")
                            .put("scenario", "saved-end-active-continuation")
                            .put("sessionId", sessionId)
                            .put("parentRunId", parent)
                            .put("audioStarted", false)
                            .put("liveSocketStarts", fixture.connection.socketStarts["/live"]?.get() ?: 0)
                            .put("priorEndEvidence", checkNotNull(arguments.getString("nativeVoicePriorEndProof")))
                            .put("approvedArithmeticRequests", org.json.JSONArray(approved))
                            .put("sameActivityReturn", true)
                            .put("acceptedChildrenCompletedAfterEnd", true)
                            .put("nativeInspector", true),
                    )
                }
                return
            }
            val calls = runBlocking { fixture.voices.sessions(checkNotNull(conversation)) }
            assertTrue(calls.sessions.any { it.sessionId == sessionId })
            compose.waitUntil(30_000) {
                history.reviewState.value.subagents.values
                    .any { it.workers.size >= 3 }
            }
            assertTrue(
                history.reviewState.value.subagents.values
                    .any { it.needsAttention },
            )
            val parent =
                history.reviewState.value.tasks
                    .single()
                    .run.id
            val workers =
                history.reviewState.value.subagents
                    .getValue(parent)
                    .workers
            val approvedWorker = workers.single { it.task.orEmpty().contains("beta", ignoreCase = true) }
            val rejectedWorker = workers.single { it.task.orEmpty().contains("alpha", ignoreCase = true) }
            val stoppedWorker = workers.single { it.task.orEmpty().contains("gamma", ignoreCase = true) }
            openChildInspector(parent)
            selectChild(children, approvedWorker.id)
            val approvedRun = checkNotNull(children.state.value.recovery).run.id
            compose.onNodeWithText("Approve child").performScrollTo().performClick()
            compose.waitUntil(20_000) {
                !children.state.value.busy &&
                    children.state.value.recovery
                        ?.pendingApproval == null
            }
            compose.onNodeWithText("Close subagent").performScrollTo().performClick()
            compose.waitUntil(20_000) {
                children.state.value.workers
                    .first { it.id == approvedWorker.id }
                    .state != "open"
            }
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
            compose.onNodeWithTag("voice.subagents:$parent").performScrollTo().assertIsDisplayed()
            selectChildAfterReopen(parent, children, rejectedWorker.id)
            val rejectedRun = checkNotNull(children.state.value.recovery).run.id
            compose.onNodeWithText("Reject child").performScrollTo().performClick()
            compose.waitUntil(20_000) {
                !children.state.value.busy &&
                    children.state.value.recovery
                        ?.pendingApproval == null
            }
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
            selectChildAfterReopen(parent, children, stoppedWorker.id)
            val stoppedRun = checkNotNull(children.state.value.recovery).run.id
            compose.onNodeWithText("Stop current work").performScrollTo().performClick()
            compose.waitUntil(20_000) {
                !children.state.value.busy &&
                    children.state.value.recovery
                        ?.run
                        ?.status in
                    setOf(
                        com.gaiaframework.gaia.core.model.RunStatus.COMPLETED,
                        com.gaiaframework.gaia.core.model.RunStatus.CANCELLED,
                        com.gaiaframework.gaia.core.model.RunStatus.FAILED,
                    )
            }
            compose.onNodeWithText("Close subagent").performScrollTo().performClick()
            compose.waitUntil(20_000) {
                children.state.value.workers
                    .first { it.id == stoppedWorker.id }
                    .state != "open"
            }
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
            assertTrue(setOf(approvedRun, rejectedRun, stoppedRun).size == 3)
            capture("saved-activity")
            assertEquals(0, fixture.connection.socketStarts["/live"]?.get() ?: 0)
            runBlocking {
                fixture.report(
                    checkNotNull(bridge),
                    JSONObject()
                        .put("status", "passed")
                        .put("scenario", "saved-child-review")
                        .put("sessionId", sessionId)
                        .put("parentRunId", parent)
                        .put("approvedChildRunId", approvedRun)
                        .put("rejectedChildRunId", rejectedRun)
                        .put("stoppedChildRunId", stoppedRun)
                        .put("closedWorkerIds", org.json.JSONArray(listOf(approvedWorker.id, stoppedWorker.id)))
                        .put("sameActivityReturn", true)
                        .put("audioStarted", false),
                )
            }
        } finally {
            instrumentation.runOnMainSync {
                history.close()
                children.stopObserving()
                store.clear()
            }
            scope.cancel()
            runBlocking { fixture.close() }
        }
    }

    @Test
    fun spokenTaskUsesNativeAudioAndCanonicalChildInspector() = spokenTask(false)

    @Test
    fun endingCallKeepsAcceptedChildrenReviewableThroughSavedHistory() = spokenTask(true)

    private fun spokenTask(endWhileActive: Boolean) {
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString(if (endWhileActive) "nativeVoiceSubagentsEndedBridge" else "nativeVoiceSubagentsBridge")
        val conversation = arguments.getString("nativeVoiceConversation")
        assumeTrue("Explicit budgeted native audio fixture required", bridge != null && conversation != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        grantAcceptanceMicrophone()
        val fixture = runBlocking { NativeVoiceLiveFixture.create(instrumentation.targetContext, checkNotNull(bridge)) }
        val store = ViewModelStore()
        var resultSpeech: NativeVoiceSubagentResultSpeechJourney? = null
        var savedHistory by mutableStateOf<VoiceSessionHistory?>(null)
        val savedScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        lateinit var children: SubagentsViewModel
        instrumentation.runOnMainSync {
            store.put("voice", fixture.viewModel)
            children = fixture.subagentsViewModel()
            store.put("children", children)
        }
        compose.setContent {
            MaterialTheme {
                ApplyVoiceAcceptanceWindowPolicy()
                CompositionLocalProvider(
                    LocalVoiceSubagentInspector provides { request, done ->
                        NativeVoiceSubagentInspector(request, done, viewModel = children)
                    },
                ) {
                    val history = savedHistory
                    if (history == null) {
                        VoiceScreen(viewModel = fixture.viewModel)
                    } else {
                        val state by history.state.collectAsStateWithLifecycle()
                        val review by history.reviewState.collectAsStateWithLifecycle()
                        VoiceHistoryDialog(state, review, { history.act(savedScope, it) }, history::close)
                    }
                }
            }
        }
        try {
            compose.waitUntil(20_000) { !fixture.viewModel.state.value.loading }
            val model =
                fixture.viewModel.state.value.models
                    .single { it.isLive }
            instrumentation.runOnMainSync {
                fixture.viewModel.onAction(VoiceAction.SelectModel(model.providerModel))
                fixture.viewModel.onAction(VoiceAction.ConversationChanged(checkNotNull(conversation)))
            }
            val deadline = NativeVoiceAcceptanceDeadline()
            compose.onNodeWithText("Start voice call").performScrollTo().performClick()
            waitForNativeCall(fixture, deadline.remaining(30_000)) { it.connection == VoiceConnectionState.ACTIVE }
            if (endWhileActive) {
                endAndRecoverAcceptedChildren(fixture, children, deadline, checkNotNull(bridge), checkNotNull(conversation), savedScope) {
                    savedHistory = it
                }
                return
            }
            resultSpeech =
                NativeVoiceSubagentResultSpeechJourney(compose, fixture, checkNotNull(bridge), listOf("391", "133"), deadline)
            val approvedChildRequests = awaitCompletedChildren(fixture, children, deadline)
            val review = fixture.viewModel.reviewState.value
            val parent =
                review.subagents.entries
                    .first { it.value.workers.size >= 2 }
                    .key
            val finalResultSpeech = checkNotNull(resultSpeech).await(parent)
            openChildInspector(parent)
            selectChild(
                children,
                review.subagents
                    .getValue(parent)
                    .workers
                    .first()
                    .id,
                deadline,
            )
            compose.waitUntil(deadline.remaining(20_000)) {
                children.state.value.messages
                    .isNotEmpty()
            }
            capture("spoken-child")
            assertTrue(fixture.audio.outputBytes.get() > 0)
            compose.waitUntil(deadline.remaining(20_000)) { fixture.audio.lastPosition.playedSamples > 0 }
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithContentDescription("Close activity").performClick()
            val recoveredSession = checkNotNull(fixture.viewModel.sessionState.value.sessionId)
            val acceptedChildren =
                review.subagents
                    .getValue(parent)
                    .workers
                    .map { it.id }
                    .toSet()
            instrumentation.runOnMainSync { fixture.viewModel.onAction(VoiceAction.SetMuted(true)) }
            fixture.disconnectOwnedLiveSocket()
            waitForNativeCall(fixture, deadline.remaining(30_000)) { it.connection == VoiceConnectionState.ACTIVE && it.restoredContext }
            assertEquals(recoveredSession, fixture.viewModel.sessionState.value.sessionId)
            assertTrue(fixture.viewModel.sessionState.value.muted)
            assertEquals(
                acceptedChildren,
                fixture.viewModel.reviewState.value.subagents
                    .getValue(parent)
                    .workers
                    .map { it.id }
                    .toSet(),
            )
            assertTrue(checkNotNull(fixture.connection.socketStarts["/live"]).get() >= 2)
            compose.onNodeWithText("End call").performClick()
            waitForNativeCall(fixture, deadline.remaining(20_000)) { it.connection == VoiceConnectionState.IDLE }
            val sessionId = checkNotNull(fixture.viewModel.sessionState.value.sessionId)
            val saved = runBlocking { fixture.voices.session(sessionId) }
            assertTrue(saved.captions.isNotEmpty())
            runBlocking {
                fixture.report(
                    checkNotNull(bridge),
                    JSONObject()
                        .put("status", "passed")
                        .put("scenario", "spoken-subagents")
                        .put("sessionId", sessionId)
                        .put("parentRunId", parent)
                        .put("workers", 2)
                        .put("captionEntries", saved.captions.size)
                        .put("outputBytes", fixture.audio.outputBytes.get())
                        .put("nativePlayedSamples", fixture.audio.lastPosition.playedSamples)
                        .put("sameSessionReconnect", true)
                        .put("acceptedChildrenPreserved", true)
                        .put("nativeInspector", true)
                        .put("approvedArithmeticRequests", org.json.JSONArray(approvedChildRequests))
                        .put("finalResultAcceptedBeforeReconnect", true)
                        .put("finalResultCaptionMatched", true)
                        .put("finalResultSoftwareDrain", true)
                        .put("resultPlayedSamplesBeforeReconnect", finalResultSpeech.getLong("resultPlayedSamples")),
                )
            }
        } catch (error: Throwable) {
            throw AssertionError("Native Live diagnostics: ${fixture.diagnostics}; playback=${fixture.audio.playbackDiagnostic()}", error)
        } finally {
            resultSpeech?.close()
            instrumentation.runOnMainSync {
                savedHistory?.close()
                children.stopObserving()
                store.clear()
            }
            savedScope.cancel()
            runBlocking { fixture.close() }
        }
    }

    private fun endAndRecoverAcceptedChildren(
        fixture: NativeVoiceLiveFixture,
        children: SubagentsViewModel,
        deadline: NativeVoiceAcceptanceDeadline,
        bridge: String,
        conversation: String,
        scope: CoroutineScope,
        showHistory: (VoiceSessionHistory) -> Unit,
    ) {
        compose.waitUntil(deadline.remaining(60_000)) {
            fixture.viewModel.reviewState.value.subagents.values
                .any { NativeVoiceSubagentApproval.pending(it.workers) != null }
        }
        val entry =
            fixture.viewModel.reviewState.value.subagents.entries.single {
                NativeVoiceSubagentApproval.pending(it.value.workers) !=
                    null
            }
        val held = checkNotNull(NativeVoiceSubagentApproval.pending(entry.value.workers))
        openChildInspector(entry.key)
        selectChild(children, held.id, deadline)
        compose.waitUntil(deadline.remaining(10_000)) {
            children.state.value.recovery
                ?.pendingApproval != null
        }
        val approvalId =
            NativeVoiceSubagentApproval.validate(
                children.state.value.workers.single {
                    it.id == held.id
                },
                checkNotNull(children.state.value.recovery),
            )
        val activeParent = runBlocking { withTimeout(deadline.remaining(5_000)) { fixture.runs.run(entry.key) } }
        NativeVoiceSubagentApproval.requireActiveParent(activeParent, conversation)
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithContentDescription("Close activity").performClick()
        val sessionId = checkNotNull(fixture.viewModel.sessionState.value.sessionId)
        compose.onNodeWithText("End call").performClick()
        waitForNativeCall(fixture, deadline.remaining(15_000)) { it.connection == VoiceConnectionState.IDLE }
        val stillPending = runBlocking { withTimeout(deadline.remaining(5_000)) { fixture.runs.recovery(checkNotNull(held.currentRunId)) } }
        assertEquals(approvalId, stillPending.pendingApproval?.approvalRequestId)
        val history =
            VoiceSessionHistory(
                fixture.voices,
                VoiceCallReview(
                    fixture.runs,
                    fixture.media,
                    fixture.conversations,
                    NativeVoiceApprovalDecisions(),
                    fixture.voices,
                    fixture.subagents,
                ),
            )
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            history.bind(scope)
            history.open(scope, sessionId, conversation)
            showHistory(history)
        }
        val approved = awaitCompletedChildren(fixture, children, deadline, history.reviewState, saved = true, expectedParent = entry.key)
        assertTrue(approvalId in approved)
        compose.waitUntil(deadline.remaining(20_000)) {
            history.reviewState.value.tasks.any {
                it.run.id == entry.key &&
                    it.run.status == com.gaiaframework.gaia.core.model.RunStatus.COMPLETED
            }
        }
        openChildInspector(entry.key, saved = true)
        selectChild(children, held.id, deadline)
        compose.waitUntil(deadline.remaining(10_000)) {
            children.state.value.messages
                .isNotEmpty()
        }
        capture("ended-work-recovered")
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
        runBlocking {
            fixture.report(
                bridge,
                JSONObject()
                    .put("status", "passed")
                    .put("scenario", "end-accepted-work-recover")
                    .put("sessionId", sessionId)
                    .put("parentRunId", entry.key)
                    .put("endedWhileParentActive", true)
                    .put("endedWithChildApprovalPending", true)
                    .put("approvedArithmeticRequests", org.json.JSONArray(approved))
                    .put("savedActivityRecovered", true)
                    .put("childrenCompletedAfterEnd", true)
                    .put("nativeInspector", true),
            )
        }
    }

    private fun awaitCompletedChildren(
        fixture: NativeVoiceLiveFixture,
        children: SubagentsViewModel,
        deadline: NativeVoiceAcceptanceDeadline,
        review: StateFlow<com.gaiaframework.gaia.core.domain.voice.VoiceReviewState> = fixture.viewModel.reviewState,
        saved: Boolean = false,
        expectedParent: String? = null,
    ): List<String> {
        val approved = mutableListOf<String>()
        var savedActivityOpen = false
        while (true) {
            compose.waitUntil(deadline.remaining(100_000)) {
                val call = fixture.viewModel.sessionState.value
                check(
                    if (saved) {
                        call.connection == VoiceConnectionState.IDLE
                    } else {
                        call.connection !in
                            setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)
                    },
                ) {
                    call.error ?: "Native call ended before child task qualification"
                }
                review.value.subagents.values.any { activity ->
                    NativeVoiceSubagentApproval.pending(activity.workers) != null || NativeVoiceSubagentApproval.complete(activity.workers)
                }
            }
            val activity =
                review.value.subagents.entries
                    .single { it.value.workers.isNotEmpty() }
            check(expectedParent == null || activity.key == expectedParent) { "Saved accepted parent changed" }
            val pending = NativeVoiceSubagentApproval.pending(activity.value.workers) ?: return approved
            openChildInspector(activity.key, saved && savedActivityOpen)
            selectChild(children, pending.id, deadline)
            compose.waitUntil(deadline.remaining(10_000)) {
                children.state.value.recovery
                    ?.pendingApproval != null
            }
            val current =
                children.state.value.workers
                    .single { it.id == pending.id }
            check(current.parentRunId == activity.key) { "Arithmetic approval parent changed" }
            val approvalId = NativeVoiceSubagentApproval.validate(current, checkNotNull(children.state.value.recovery))
            check(approvalId !in approved) { "Arithmetic approval was already decided" }
            compose.onNodeWithText("Approve child").performScrollTo().performClick()
            compose.waitUntil(deadline.remaining(20_000)) {
                val state = children.state.value
                check(state.error == null) { "Arithmetic approval could not be confirmed" }
                !state.busy && state.recovery?.pendingApproval?.approvalRequestId != approvalId
            }
            approved.add(approvalId)
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
            savedActivityOpen = saved
            if (!saved) compose.onNodeWithContentDescription("Close activity").performClick()
            compose.waitUntil(deadline.remaining(20_000)) {
                review.value.subagents[activity.key]
                    ?.workers
                    ?.firstOrNull { it.id == pending.id }
                    ?.needsApprovalReview == false
            }
        }
    }

    private fun openChildInspector(
        parent: String,
        saved: Boolean = false,
    ) {
        if (!saved) compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithTag("voice.subagents:$parent").performScrollTo().performClick()
    }

    private fun capture(stage: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val prefix = InstrumentationRegistry.getArguments().getString("nativeScreenshotPrefix") ?: return
        compose.waitForIdle()
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val file = java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "$prefix-$stage.png")
        file.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }

    private fun selectChild(
        model: SubagentsViewModel,
        id: String,
        deadline: NativeVoiceAcceptanceDeadline? = null,
    ) {
        compose.waitUntil(deadline?.remaining(20_000) ?: 20_000) {
            model.state.value.workers
                .any { it.id == id }
        }
        compose.onNodeWithTag("SubagentWorker:$id").performScrollTo().performClick()
        compose.waitUntil(deadline?.remaining(20_000) ?: 20_000) { model.state.value.recovery != null && !model.state.value.loading }
    }

    private fun selectChildAfterReopen(
        parent: String,
        model: SubagentsViewModel,
        id: String,
    ) {
        compose.onNodeWithTag("voice.subagents:$parent").performScrollTo().performClick()
        selectChild(model, id)
    }

    private fun waitForNativeCall(
        fixture: NativeVoiceLiveFixture,
        timeout: Long,
        ready: (com.gaiaframework.gaia.core.model.VoiceSessionState) -> Boolean,
    ) {
        compose.waitUntil(timeout) {
            val state = fixture.viewModel.sessionState.value
            check(state.connection != VoiceConnectionState.FAILED) { state.error ?: "Native voice failed" }
            ready(state)
        }
    }
}
