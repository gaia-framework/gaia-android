package com.gaiaframework.gaia

import android.os.Bundle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.feature.chats.SubagentsDialog
import com.gaiaframework.gaia.feature.chats.SubagentsViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Explicit isolated loopback candidate only. Real provider requests; no retained account/session storage. */
@RunWith(AndroidJUnit4::class)
class NativeSubagentsLiveAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun inspectsRetainedWorkerReportsAcrossCanonicalParentRuns() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("subagentsRetainedBridge")
        val conversation = args.getString("subagentsConversation")
        val parent = args.getString("subagentsParent")
        val workerId = args.getString("subagentsWorker")
        val origin = args.getString("subagentsOrigin")
        val expectedAssignments = args.getString("subagentsExpectedAssignments")?.toIntOrNull() ?: 2
        val expectedName = args.getString("subagentsExpectedName")
        assumeTrue(
            "Explicit disposable retained-worker fixture required",
            listOf(bridge, conversation, parent, workerId, origin).all {
                it !=
                    null
            },
        )
        val fixture =
            runBlocking {
                NativeImageLiveFixture.create(instrumentation.targetContext, checkNotNull(bridge), "azure/gpt-6.1-sol", emptyList())
            }
        val store = ViewModelStore()
        lateinit var initial: SubagentsViewModel
        instrumentation.runOnMainSync {
            initial = fixture.subagentsViewModel()
            store.put("retained-worker", initial)
        }
        var model by mutableStateOf(initial)
        compose.setContent {
            key(model) { MaterialTheme { SubagentsDialog(checkNotNull(conversation), parent, {}, {}, model) } }
        }
        try {
            compose.waitUntil(60_000) {
                model.state.value.workers
                    .any { it.id == workerId }
            }
            compose.onNodeWithTag("SubagentWorker:$workerId:$parent").performScrollTo().performClick()
            compose.waitUntil(60_000) { model.state.value.runs.size >= 2 }

            fun verifyCanonicalHistory() {
                val state = model.state.value
                val worker = state.workers.first { it.id == workerId }
                assertEquals(origin, worker.parentRunId)
                assertEquals(conversation, worker.parentConversationId)
                assertEquals("open", worker.state)
                assertEquals(null, worker.currentRunId)
                assertEquals(expectedAssignments, state.runs.size)
                assertTrue(
                    state.runs
                        .map { it.parentRunId }
                        .toSet()
                        .containsAll(setOf(origin, parent)),
                )
                assertEquals(expectedAssignments, worker.reports.size)
                expectedName?.let { assertEquals(it, worker.name) }
                assertEquals(state.runs.map { it.parentRunId }.toSet(), worker.reports.map { it.parentRunId }.toSet())
                assertTrue(
                    worker.reports.all { report ->
                        state.runs.any {
                            it.id == report.childRunId &&
                                it.parentRunId == report.parentRunId
                        }
                    },
                )
            }
            compose.runOnIdle { verifyCanonicalHistory() }
            expectedName?.let { name ->
                compose.onNodeWithTag("SubagentWorker:$workerId:$parent").assertTextContains(name)
                val worker =
                    model.state.value.workers
                        .first { it.id == workerId }
                val original = checkNotNull(worker.assignment)
                assertTrue(original.isNotBlank())
                assertTrue(!worker.task.isNullOrBlank() && worker.task != original)
                compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Details"))
                compose.onNodeWithText("Details").performClick()
                compose.onNodeWithText("Show assignment").performScrollTo().performClick()
                compose.onNodeWithTag("SubagentFullAssignment").assertTextContains(original)
                compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("All activity"))
                compose.onNodeWithText("All activity").performClick()
            }
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasTestTag("SubagentWorker:$workerId:$parent"))
            compose.onNodeWithTag("SubagentWorker:$workerId:$parent").assertTextContains("Completed")
            compose.onNodeWithTag("SubagentWorker:$workerId:$parent").assertTextContains(
                "Retained in this conversation and available for another assignment.",
            )
            instrumentation.uiAutomation.waitForIdle(250, 3_000)
            val statusScreenshot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            java.io
                .File(instrumentation.targetContext.getExternalFilesDir(null), "retained-worker-status.png")
                .outputStream()
                .use { statusScreenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            statusScreenshot.recycle()
            val report =
                model.state.value.workers
                    .first { it.id == workerId }
                    .reports
                    .first()
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasTestTag("SubagentProgressReport:${report.id}"))
            compose.onNodeWithTag("SubagentProgressReport:${report.id}").assertIsDisplayed()
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Send follow-up"))
            compose.onNodeWithText("Send follow-up").assertIsNotEnabled()
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(
                hasText("Retained for the next task. Start a delegated parent task to send another instruction."),
            )
            compose
                .onNodeWithText(
                    "Retained for the next task. Start a delegated parent task to send another instruction.",
                ).assertIsDisplayed()
            val screenshot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            java.io
                .File(instrumentation.targetContext.getExternalFilesDir(null), "retained-worker-canonical.png")
                .outputStream()
                .use { screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            screenshot.recycle()
            compose.runOnIdle {
                model.stopObserving()
                store.clear()
            }
            instrumentation.runOnMainSync {
                model = fixture.subagentsViewModel()
                store.put("retained-worker-recreated", model)
                model.observe(checkNotNull(conversation), parent)
                model.selectWorker(checkNotNull(workerId))
            }
            compose.waitUntil(60_000) { model.state.value.runs.size == expectedAssignments }
            compose.runOnIdle { verifyCanonicalHistory() }
        } finally {
            instrumentation.runOnMainSync {
                model.stopObserving()
                store.clear()
            }
            fixture.close()
        }
    }

    @Test
    fun inspectsExistingCanonicalSubagentOverview() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("subagentsOverviewBridge")
        val conversationId = arguments.getString("subagentsConversation")
        val longHistory = arguments.getString("subagentsLongHistory") == "true"
        assumeTrue("Explicit read-only canonical overview required", bridge != null && conversationId != null)
        val fixture =
            runBlocking {
                NativeImageLiveFixture.create(instrumentation.targetContext, checkNotNull(bridge), "azure/gpt-6.1-sol", emptyList())
            }
        val store = ViewModelStore()
        lateinit var initialModel: SubagentsViewModel
        instrumentation.runOnMainSync {
            initialModel = fixture.subagentsViewModel()
            store.put("native-subagents-overview", initialModel)
        }
        var model by mutableStateOf(initialModel)
        compose.setContent {
            key(
                model,
            ) { MaterialTheme { SubagentsDialog(checkNotNull(conversationId), arguments.getString("subagentsParent"), {}, {}, model) } }
        }
        try {
            compose.waitUntil(60_000) { model.state.value.workers.size >= if (longHistory) 1 else 2 }
            val worker =
                model.state.value.workers
                    .first()
            assertTrue(!worker.task.isNullOrBlank())
            assertTrue(!worker.latestUpdate.isNullOrBlank())
            assertTrue(!worker.createdAt.isNullOrBlank())
            compose.onNodeWithTag("SubagentWorker:${worker.id}").performScrollTo().performClick()
            compose.waitUntil(60_000) {
                model.state.value.messages
                    .isNotEmpty()
            }
            if (longHistory) {
                assertEquals(2, model.state.value.runs.size)
                assertTrue(
                    model.state.value.runs
                        .all { it.status == RunStatus.COMPLETED },
                )
                assertTrue(
                    model.state.value.messages
                        .flatMap { it.content }
                        .count { it.functionName?.startsWith("workspace_") == true } >= 14,
                )
            }
            compose.onNodeWithText("Details").performScrollTo().performClick()
            compose.onNodeWithText("Show frozen instructions").performScrollTo().assertIsDisplayed()
            if (longHistory) {
                val original =
                    model.state.value.messages
                        .first { it.role == "user" }
                        .content
                        .filter { it.type == "text" }
                        .mapNotNull { it.text }
                        .joinToString("\n\n")
                assertTrue(original.length > 240)
                compose.onNodeWithText("Show assignment").performScrollTo().performClick()
                compose.onNodeWithTag("SubagentFullAssignment").assertTextContains(original)
            }
            compose.onNodeWithText("Assignments").performScrollTo().performClick()
            if (worker.state == "closed") {
                compose.onNodeWithText("Stop current work").assertDoesNotExist()
                compose.onNodeWithText("Close subagent").assertDoesNotExist()
            }
            compose.runOnIdle {
                model.stopObserving()
                store.clear()
            }
            instrumentation.runOnMainSync {
                model = fixture.subagentsViewModel()
                store.put("native-subagents-overview-recreated", model)
                model.observe(checkNotNull(conversationId), arguments.getString("subagentsParent"))
                model.selectWorker(worker.id)
            }
            compose.waitUntil(60_000) {
                model.state.value.messages
                    .isNotEmpty()
            }
            val fragment =
                if (longHistory) {
                    "5,800"
                } else if (model.state.value.messages.flatMap { it.content }.any {
                        it.text?.contains("391") ==
                            true
                    }
                ) {
                    "391"
                } else {
                    "133"
                }
            val recoveredMessage =
                model.state.value.messages.first { message ->
                    message.role == "assistant" && message.content.any { it.text?.contains(fragment) == true }
                }
            val messageTag = "SubagentTranscriptMessage:${recoveredMessage.id}"
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasTestTag(messageTag))
            compose.onNodeWithTag(messageTag).assertIsDisplayed()
        } finally {
            instrumentation.runOnMainSync {
                model.stopObserving()
                store.clear()
            }
            fixture.close()
        }
    }

    @Test
    fun canonicalChildApprovalNativeFollowUpStopAndClose() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("subagentsControlledBridge")
        val conversationId = arguments.getString("subagentsConversation")
        val parentRunId = arguments.getString("subagentsParent")
        val workerId = arguments.getString("subagentsWorker")
        assumeTrue(
            "Explicit canonical approval fixture required",
            bridge != null && conversationId != null && parentRunId != null && workerId != null,
        )
        val fixture =
            runBlocking {
                NativeImageLiveFixture.create(instrumentation.targetContext, checkNotNull(bridge), "azure/gpt-6.1-sol", emptyList())
            }
        val store = ViewModelStore()
        lateinit var model: SubagentsViewModel
        instrumentation.runOnMainSync {
            model = fixture.subagentsViewModel()
            store.put("native-subagents-controlled", model)
        }
        compose.setContent {
            MaterialTheme { SubagentsDialog(checkNotNull(conversationId), parentRunId, {}, {}, model) }
        }
        try {
            compose.waitUntil(60_000) { model.state.value.workers.size >= 2 }
            val workerIndex =
                model.state.value.workers
                    .indexOfFirst { it.id == workerId }
            check(workerIndex >= 0)
            compose.onNodeWithTag("SubagentWorker:${model.state.value.workers[workerIndex].id}").performScrollTo().performClick()
            compose.waitUntil(60_000) {
                model.state.value.recovery
                    ?.pendingApproval != null
            }
            val firstRunId = checkNotNull(model.state.value.recovery).run.id
            nativeInspectorClick("Approve child")
            compose.waitUntil(60_000) {
                model.state.value.recovery
                    ?.run
                    ?.status == RunStatus.COMPLETED
            }
            val completedTools =
                model.state.value.messages
                    .filter { it.runId == firstRunId }
                    .flatMap { it.content }
                    .filter { it.type == "tool_invocation" }
            assertTrue(completedTools.isNotEmpty())
            assertTrue(completedTools.none { it.status == "requires_approval" })
            assertEquals(
                null,
                model.state.value.recovery
                    ?.pendingApproval,
            )
            nativeFollowUp("Fixture approval follow-up for Stop")
            compose.waitUntil(60_000) {
                model.state.value.runs.size >= 2 &&
                    model.state.value.recovery
                        ?.pendingApproval != null
            }
            assertTrue(
                model.state.value.recovery
                    ?.run
                    ?.id != firstRunId,
            )
            nativeInspectorClick("Stop current work")
            compose.waitUntil(60_000) {
                model.state.value.recovery
                    ?.run
                    ?.status == RunStatus.CANCELLED
            }
            assertEquals(
                "open",
                model.state.value.workers
                    .first { it.id == workerId }
                    .state,
            )
            nativeInspectorClick("Close subagent")
            compose.waitUntil(60_000) {
                model.state.value.workers
                    .first { it.id == workerId }
                    .state == "closed"
            }
            assertTrue(
                model.state.value.parents
                    .first { it.id == parentRunId }
                    .status !in TERMINAL,
            )
            assertTrue(
                model.state.value.workers
                    .any { it.id != workerId && it.state == "open" },
            )
        } finally {
            instrumentation.runOnMainSync {
                model.stopObserving()
                store.clear()
            }
            fixture.close()
        }
    }

    private fun nativeFollowUp(text: String) {
        compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Follow-up for this worker"))
        compose.onNodeWithText("Follow-up for this worker").performTextInput(text)
        nativeInspectorClick("Send follow-up")
    }

    private fun nativeInspectorClick(label: String) {
        compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performClick()
    }

    @Test
    fun existingHistoryAfterProcessRestartAndTransportReconnect() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("subagentsBridge")
        val conversationId = arguments.getString("subagentsConversation")
        val parentRunId = arguments.getString("subagentsParent")
        assumeTrue(
            "Explicit disposable history and transport coordination required",
            bridge != null && conversationId != null && parentRunId != null,
        )
        val fixture =
            runBlocking {
                NativeImageLiveFixture.create(
                    instrumentation.targetContext,
                    checkNotNull(bridge),
                    "azure/gpt-6.1-sol",
                    emptyList(),
                )
            }
        val store = ViewModelStore()
        lateinit var model: SubagentsViewModel
        instrumentation.runOnMainSync {
            model = fixture.subagentsViewModel()
            store.put("native-subagents-history", model)
        }
        compose.setContent {
            MaterialTheme { SubagentsDialog(checkNotNull(conversationId), parentRunId, {}, {}, model) }
        }
        try {
            compose.waitUntil(60_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            val worker =
                model.state.value.workers
                    .single()
            compose.onNodeWithTag("SubagentWorker:${worker.id}").performScrollTo().performClick()
            compose.waitUntil(60_000) {
                model.state.value.runs.size >= 2 &&
                    model.state.value.messages
                        .isNotEmpty()
            }
            instrumentation.sendStatus(2, Bundle().apply { putString("subagentsTransport", "ready-for-reverse-disconnect") })
            compose.waitUntil(60_000) { model.state.value.error != null }
            compose.onNodeWithText("Child tasks are unavailable. Reconnecting…").performScrollTo().assertIsDisplayed()
            instrumentation.sendStatus(2, Bundle().apply { putString("subagentsTransport", "disconnect-observed") })
            compose.waitUntil(60_000) {
                model.state.value.error == null &&
                    model.state.value.messages
                        .isNotEmpty()
            }
            assertEquals(worker.id, model.state.value.selectedId)
            assertTrue(model.state.value.runs.size >= 2)
        } finally {
            instrumentation.runOnMainSync {
                model.stopObserving()
                store.clear()
            }
            fixture.close()
        }
    }

    @Test
    fun modelDelegationHistoryAndRecreatedNativeInspector() {
        val bridge = InstrumentationRegistry.getArguments().getString("subagentsBridge")
        assumeTrue("Explicit disposable backend session bridge required", bridge != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val fixture =
            runBlocking {
                NativeImageLiveFixture.create(instrumentation.targetContext, checkNotNull(bridge), "azure/gpt-6.1-sol", emptyList())
            }
        val marker = "native-${UUID.randomUUID()}"
        val conversation =
            runBlocking {
                fixture.dependencies.conversations.create(
                    NewConversation("Native subagents acceptance", "azure/gpt-6.1-sol", delegationEnabled = true),
                )
            }
        val parent =
            runBlocking {
                fixture.dependencies.runs.create(
                    NewRun(
                        conversation.id,
                        listOf(
                            RunContent(
                                "text",
                                "Use subagent_spawn for exactly one worker. Tell it to remember $marker and reply READY. " +
                                    "Use subagent_wait, then subagent_message asking it to repeat the remembered marker " +
                                    "without supplying the marker again. " +
                                    "Wait for the follow-up, then finish with the remembered marker. Do not close the worker yourself.",
                            ),
                        ),
                        model = "azure/gpt-6.1-sol",
                    ),
                )
            }
        val store = ViewModelStore()
        lateinit var initialModel: SubagentsViewModel
        instrumentation.runOnMainSync {
            initialModel = fixture.subagentsViewModel()
            store.put("native-subagents", initialModel)
        }
        var model by mutableStateOf(initialModel)
        compose.setContent {
            key(model) { MaterialTheme { SubagentsDialog(conversation.id, parent.id, {}, {}, model) } }
        }
        try {
            compose.waitUntil(240_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            compose.waitUntil(240_000) {
                model.state.value.parents
                    .firstOrNull { it.id == parent.id }
                    ?.status in TERMINAL
            }
            assertEquals(
                RunStatus.COMPLETED,
                model.state.value.parents
                    .first { it.id == parent.id }
                    .status,
            )
            val worker =
                model.state.value.workers
                    .single()
            compose.onNodeWithTag("SubagentWorker:${worker.id}").performScrollTo().performClick()
            compose.waitUntil(60_000) {
                model.state.value.runs.size >= 2 &&
                    model.state.value.messages
                        .isNotEmpty()
            }
            assertTrue(
                model.state.value.messages
                    .flatMap { it.content }
                    .any { it.text?.contains(marker) == true },
            )
            compose.onNodeWithText("Details").performScrollTo().performClick()
            compose.onNodeWithText("Show frozen instructions").performScrollTo().assertIsDisplayed()

            // Recreate inspection from server history without relying on an SSE connection or cached content.
            compose.runOnIdle {
                model.stopObserving()
                store.clear()
            }
            instrumentation.runOnMainSync {
                model = fixture.subagentsViewModel()
                store.put("native-subagents-recreated", model)
                model.observe(conversation.id, parent.id)
                model.selectWorker(worker.id)
            }
            compose.waitUntil(60_000) {
                model.state.value.runs.size >= 2 &&
                    model.state.value.messages
                        .isNotEmpty()
            }
            assertTrue(
                model.state.value.messages
                    .flatMap { it.content }
                    .any { it.text?.contains(marker) == true },
            )
            val recoveredMessage =
                model.state.value.messages.first { message ->
                    message.role == "assistant" && message.content.any { it.text?.contains(marker) == true }
                }
            val messageTag = "SubagentTranscriptMessage:${recoveredMessage.id}"
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasTestTag(messageTag))
            compose.onNodeWithTag(messageTag).assertIsDisplayed()
            assertTrue(runBlocking { fixture.dependencies.conversations.conversations() }.none { it.id == worker.conversationId })
        } finally {
            instrumentation.runOnMainSync {
                model.stopObserving()
                store.clear()
            }
            runBlocking { fixture.dependencies.runs.cancel(parent.id) }
            fixture.close()
        }
    }

    private companion object {
        val TERMINAL = setOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED)
    }
}
