package com.gaiaframework.gaia.feature.chats

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.model.ChatDefaults
import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadReceipt
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentPage
import com.gaiaframework.gaia.core.model.SubagentProgressReport
import com.gaiaframework.gaia.core.model.SubagentRunPage
import com.gaiaframework.gaia.core.model.WorkUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Native Compose acceptance with disposable in-memory domain fixtures; no retained account or provider calls. */
@RunWith(AndroidJUnit4::class)
class SubagentsDialogAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun retainedWorkerFromCompletedTaskCanFollowUpIntoFreshParentWithoutWorkers() {
        val fixture =
            ChildTaskFixture().apply {
                parent = parent.copy(status = RunStatus.COMPLETED)
                freshParent = parent.copy(id = "fresh", status = RunStatus.RUNNING)
                worker = worker.copy(currentRunId = null, parentConversationId = "conversation", latestRunStatus = "completed")
                childRun = childRun.copy(status = RunStatus.COMPLETED)
                approval = null
            }
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        compose.setContent { MaterialTheme { SubagentsLauncher("conversation", "parent", {}, model) } }
        try {
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            compose.onNodeWithText("Subagents", substring = true).performClick()
            compose.onNodeWithTag("SubagentOverviewWorker:child").performScrollTo().performClick()
            compose.waitUntil(10_000) { model.state.value.recovery != null }
            showCurrentActivity(model)
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Follow-up for this worker"))
            compose.onNodeWithText("Follow-up for this worker").performTextInput("Next assignment")
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Send follow-up"))
            compose.onNodeWithText("Send follow-up").assertIsEnabled().performClick()
            compose.waitUntil(10_000) { fixture.followUpParent == "fresh" }
            compose.runOnIdle {
                assertEquals("parent", model.state.value.parentRunId)
                assertEquals("child", fixture.followUpId)
                fixture.delegationAllowed = false
                model.selectWorker("child")
                model.draftChanged("Blocked instruction")
            }
            compose.waitUntil(10_000) { model.state.value.activeDelegatedParentId == null && !model.state.value.loading }
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Send follow-up"))
            compose.onNodeWithText("Send follow-up").assertIsNotEnabled()
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun retainedWorkerReportsStayDistinctAndIdleBetweenTasks() {
        val fixture =
            ChildTaskFixture().apply {
                includeHistoryParent = true
                reuseWorkerAcrossParents = true
                parent = parent.copy(status = RunStatus.COMPLETED)
                childRun = childRun.copy(status = RunStatus.COMPLETED, parentRunId = "parent", subagentId = "child")
                worker =
                    worker.copy(
                        name = "Source reviewer",
                        task = "Compare both sources.",
                        parentRunId = "origin",
                        parentConversationId = "conversation",
                        currentRunId = null,
                        latestRunStatus = "completed",
                        latestRunStatusDetail = "waiting_for_approval",
                        reports =
                            listOf(
                                SubagentProgressReport(
                                    "report",
                                    "child",
                                    "child-run",
                                    "parent",
                                    1,
                                    "Checked the first source",
                                    "2026-10-21T12:00:00Z",
                                ),
                            ),
                    )
                approval = null
            }
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        compose.setContent { MaterialTheme { SubagentsLauncher("conversation", "parent", {}, model) } }
        try {
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            compose.onNodeWithText("Subagents", substring = true).performClick()
            compose.onNodeWithTag("SubagentOverviewWorker:child").performScrollTo().performClick()
            compose.onNodeWithTag("SubagentOverviewWorker:child").assertTextContains("Source reviewer")
            compose.onNodeWithTag("SubagentOverviewWorker:child").assertTextContains("Compare both sources.")
            compose.onNodeWithTag("SubagentOverviewWorker:child").assertTextContains(
                "Retained in this conversation and available for another assignment.",
            )
            captureNativeLayout("named-worker")
            compose.waitUntil(10_000) { model.state.value.recovery != null }
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasTestTag("SubagentProgressReport:report"))
            compose.onNodeWithText("Checked the first source").assertIsDisplayed()
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Send follow-up"))
            compose.onNodeWithText("Send follow-up").assertIsNotEnabled()
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(
                hasText("Retained for the next task. Start a delegated parent task to send another instruction."),
            )
            compose
                .onNodeWithText(
                    "Retained for the next task. Start a delegated parent task to send another instruction.",
                ).assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(
                    "origin",
                    model.state.value.selectedWorker
                        ?.parentRunId,
                )
                assertEquals("Completed", workerStatus(checkNotNull(model.state.value.selectedWorker)))
            }
            captureNativeLayout("retained-progress-idle")
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun runLauncherRetainsGroupedInspectorAndSelectionAcrossDisplayChanges() {
        val fixture =
            ChildTaskFixture().apply {
                includeHistoryParent = true
                worker =
                    worker.copy(
                        createdAt = "2026-10-21T15:00:00Z",
                        currentRunStatus = "running",
                        currentRunStatusDetail = "waiting_for_approval",
                    )
            }
        val dark = mutableStateOf(false)
        val fontScale = mutableStateOf(1f)
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        val display =
            ChatsUiState(
                selectedConversationId = "conversation",
                subagentParentByResult = mapOf("answer" to "parent"),
                messages =
                    listOf(
                        ConversationMessage(
                            "question",
                            1,
                            "user",
                            null,
                            listOf(RunContent("text", "Compare the latest reports")),
                            null,
                            "conversation",
                        ),
                        ConversationMessage(
                            "answer",
                            2,
                            "assistant",
                            null,
                            listOf(RunContent("text", "Reports retained for inspection.")),
                            null,
                            "conversation",
                        ),
                    ),
            )
        compose.setContent {
            MaterialTheme(colorScheme = if (dark.value) darkColorScheme() else lightColorScheme()) {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale.value),
                    LocalComputerPicker provides remember { inertComputerPicker() },
                ) {
                    androidx.compose.material3.Surface {
                        Box(Modifier.safeDrawingPadding()) {
                            ConversationSubagents(display, {}, model) {
                                ConversationDetailPane(
                                    display,
                                    ChatVoicePanelBinding(
                                        com.gaiaframework.gaia.core.model
                                            .VoiceSessionState(),
                                        com.gaiaframework.gaia.core.domain.voice
                                            .VoiceReviewState(),
                                        {
                                        },
                                        {},
                                    ),
                                    ChatAttachmentLaunchers(ChatFilePicker({}, {}, {}, {}, false), {}, {}),
                                    {},
                                    {},
                                )
                            }
                        }
                    }
                }
            }
        }
        try {
            compose.waitUntil(10_000) { model.state.value.taskGroups.size == 2 }
            compose.onNodeWithTag("ConversationSubagents").assertDoesNotExist()
            compose.onNodeWithContentDescription("Chat options").performClick()
            compose.onNodeWithTag("ConversationSubagents").assertIsDisplayed()
            captureNativeLayout("conversation-options")
            compose.onNodeWithTag("ConversationSubagents").performClick()
            compose.onNodeWithTag("SubagentInspectorList").assertIsDisplayed()
            compose.onNodeWithTag("ConversationSubagents").assertDoesNotExist()
            compose.runOnIdle { assertEquals(null, model.state.value.selectedId) }
            captureNativeLayout("conversation-overview")
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithTag("RunSubagents:parent").assertIsDisplayed().performClick()
            compose.onNodeWithTag("SubagentParent:parent").assertDoesNotExist()
            compose.onNodeWithTag("SubagentOverviewWorker:old-child").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("SubagentOverviewWorker:child").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.recovery
                    ?.pendingApproval != null
            }
            compose.onNodeWithText("Done").performClick()
            compose.runOnIdle {
                model.draftChanged("Keep this instruction")
                dark.value = true
                fontScale.value = 1.6f
            }
            compose.onNodeWithTag("RunSubagents:parent").assertIsDisplayed().performClick()
            compose.runOnIdle {
                assertEquals(null, model.state.value.selectedId)
                assertEquals("Keep this instruction", model.state.value.draft)
            }
            compose.onNodeWithTag("SubagentParent:history").assertDoesNotExist()
            compose.onNodeWithTag("SubagentOverviewWorker:old-child").performScrollTo().assertIsDisplayed()
            captureNativeLayout("conversation-grouped-inspector")
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithTag("RunSubagents:parent").performClick()
            compose.waitUntil(10_000) { model.inspectorOpen.value }
            compose.runOnIdle { assertEquals(null, model.state.value.selectedId) }
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun responseAnchorsHistoricalSubagentLauncherAboveAlignedMessageActions() {
        val fixture = ChildTaskFixture()
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        val message =
            ConversationMessage(
                "historical-result",
                1,
                "assistant",
                null,
                listOf(RunContent("text", "A retained parent result.")),
                null,
                "conversation",
            )
        val state =
            ChatsUiState(
                selectedConversationId = "conversation",
                presentationRunId = "newer-parent",
                subagentParentByResult = mapOf(message.id to "parent"),
            )
        compose.setContent { MaterialTheme { Box(Modifier.safeDrawingPadding()) { ChatMessageCard(message, state, {}, {}, model) } } }
        try {
            val content = compose.onNodeWithText("A retained parent result.").fetchSemanticsNode().boundsInRoot
            val chip = compose.onNodeWithText("Subagents").fetchSemanticsNode().boundsInRoot
            val actions = compose.onNodeWithContentDescription("Copy message").fetchSemanticsNode().boundsInRoot
            org.junit.Assert.assertTrue(chip.top >= content.bottom)
            org.junit.Assert.assertTrue(actions.top >= chip.bottom)
            org.junit.Assert.assertTrue(kotlin.math.abs(chip.left - actions.left) <= 6f)
            captureNativeLayout("message-launcher")
            compose.onNodeWithText("Subagents").performClick()
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            assertEquals("parent", model.state.value.parentRunId)
            compose.onNodeWithTag("SubagentOverviewWorker:child").assertIsDisplayed()
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun parentWithoutResultStillOpensItsExactDurableChildHistory() {
        val fixture = ChildTaskFixture()
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        val state = ChatsUiState(selectedConversationId = "conversation", delegatedParentIds = setOf("parent"))
        compose.setContent {
            MaterialTheme {
                Box(
                    Modifier.safeDrawingPadding(),
                ) { UnanchoredSubagentActivity(state, "parent", {}, model) }
            }
        }
        try {
            compose.onNodeWithText("GAIA task activity").assertIsDisplayed()
            compose.onNodeWithText("Subagents").performClick()
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            assertEquals("parent", model.state.value.parentRunId)
            compose.onNodeWithTag("SubagentOverviewWorker:child").assertIsDisplayed()
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithText("GAIA task activity").assertIsDisplayed()
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun openFallbackInspectorSurvivesCanonicalResponseHydration() {
        val fixture = ChildTaskFixture()
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        val hydrated = mutableStateOf(false)
        val message =
            ConversationMessage(
                "result",
                1,
                "assistant",
                null,
                listOf(RunContent("text", "Completed response")),
                null,
                "conversation",
                runId = "parent",
            )
        val state = ChatsUiState(selectedConversationId = "conversation", delegatedParentIds = setOf("parent"))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.safeDrawingPadding()) {
                    if (hydrated.value) {
                        ChatMessageCard(message, state.copy(messages = listOf(message)), {}, {}, model)
                    } else {
                        UnanchoredSubagentActivity(state, "parent", {}, model)
                    }
                }
            }
        }
        try {
            compose.onNodeWithText("Subagents").performClick()
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            compose.onNodeWithText("Task to delegate").performScrollTo().performTextInput("Unsent preserved instruction")
            compose.runOnIdle { hydrated.value = true }
            compose.onNodeWithText("Unsent preserved instruction").assertIsDisplayed()
            assertEquals("parent", model.state.value.parentRunId)
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithText("Completed response").assertIsDisplayed()
            compose.onNodeWithText("Subagents", substring = true).assertIsDisplayed()
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun liveActivityHandsExactAcceptedTaskToChildInspectorAndReturnsWithoutEndingAudio() {
        val fixture = ChildTaskFixture()
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        val parent = RunRecovery(Run("parent", "conversation", RunStatus.WAITING_FOR_SUBAGENTS), 1, emptyList(), null)
        val session =
            com.gaiaframework.gaia.core.model.VoiceSessionState(
                sessionId = "saved-call",
                conversationId = "conversation",
                live = true,
            )
        val review =
            com.gaiaframework.gaia.core.domain.voice.VoiceReviewState(
                tasks = listOf(parent),
                subagents =
                    mapOf(
                        "parent" to
                            com.gaiaframework.gaia.core.domain.voice.VoiceSubagentActivity(
                                listOf(
                                    fixture.worker.copy(
                                        currentRunStatus = "waiting_for_approval",
                                    ),
                                ),
                            ),
                    ),
            )
        var inspected: com.gaiaframework.gaia.core.ui.voice.VoiceSubagentInspection? = null
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    com.gaiaframework.gaia.core.ui.voice.LocalVoiceSubagentInspector provides { request, done ->
                        inspected = request
                        SubagentsDialog(request.conversationId, request.parentRunId, {}, done, model)
                    },
                ) {
                    com.gaiaframework.gaia.core.ui.voice
                        .LiveVoicePanel(session, review, {}, {})
                }
            }
        }
        try {
            compose.onNodeWithContentDescription("Call activity").assertIsDisplayed().performClick()
            compose.onNodeWithTag("voice.subagents:parent").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            assertEquals(
                com.gaiaframework.gaia.core.ui.voice
                    .VoiceSubagentInspection("saved-call", "conversation", "parent"),
                inspected,
            )
            compose.onNodeWithTag("voice.activity.sheet").assertDoesNotExist()
            compose.onNodeWithTag("SubagentOverviewWorker:child").performScrollTo().performClick()
            compose.waitUntil(10_000) { model.state.value.recovery != null }
            compose.onNodeWithText("Approve child").performScrollTo().performClick()
            compose.waitUntil(10_000) { fixture.approved != null }
            assertEquals("child-run:approval", fixture.approved)
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
            compose.onNodeWithTag("voice.subagents:parent").assertIsDisplayed()
            captureNativeLayout("live-activity")
            compose.onNodeWithContentDescription("Close activity").performClick()
            compose.onNodeWithContentDescription("Call activity").assertIsDisplayed()
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun uncertainSavedPolicyKeepsPermissionHiddenUntilCanonicalRetrySucceeds() {
        val fixture = ChildTaskFixture().apply { simulateUncertainPolicy = true }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val state =
            MutableStateFlow(
                ChatsUiState(
                    selectedConversationId = "conversation",
                    delegationEnabled = true,
                    delegationSaving = true,
                ),
            )
        val updater = ChatDelegationUpdater(fixture)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { updater.update(scope, state, true) }
        compose.setContent {
            val current by state.collectAsState()
            MaterialTheme { ChatConfigurationDialog(current, {}) { if (it == ChatsAction.Refresh) updater.recover(scope, state) } }
        }
        try {
            compose.waitUntil(10_000) { state.value.delegationRecoveryRequired }
            compose.onNodeWithText("Delegation permission is unconfirmed.").assertIsDisplayed()
            compose.onNodeWithContentDescription("Allow delegation").assertDoesNotExist()
            compose.runOnIdle {
                org.junit.Assert.assertTrue(state.value.runWriteBlocked)
                fixture.delegationReadFails = false
            }
            compose.onNodeWithText("Recover delegation settings").performClick()
            compose.waitUntil(10_000) { !state.value.runWriteBlocked }
            compose.onNodeWithContentDescription("Allow delegation").assertIsOn()
            compose.runOnIdle { assertEquals(1, fixture.delegationWrites) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun longAssignmentKeepsOverviewAndContextReadable() {
        val assignment =
            "Review the subagent experience across narrow phone screens. " +
                "Preserve canonical worker identity, approvals, Stop current work, Close subagent, " +
                "complete history and frozen instructions. " +
                "Check task titles, model and elapsed metadata, latest progress and terminal result previews without hiding the assignment."
        val fixture =
            ChildTaskFixture().apply {
                worker =
                    worker.copy(
                        task = assignment,
                        model = "azure/gpt-6.1-sol",
                        currentRunStatus = "running",
                        latestUpdate = "Checked **phone layouts** and saved history.",
                        createdAt = "2026-10-20T20:00:00Z",
                    )
                approval = null
                includeAssignmentMessage = true
            }
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        compose.setContent { MaterialTheme { SubagentsLauncher("conversation", "parent", {}, model) } }
        try {
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            compose.onNodeWithText("Subagents", substring = true).performClick()
            compose.onNodeWithText("Checked phone layouts and saved history.").assertIsDisplayed()
            captureNativeLayout("overview")
            compose.onNodeWithTag("SubagentOverviewWorker:child").performScrollTo().performClick()
            compose.waitUntil(10_000) { model.state.value.recovery != null }
            showCurrentActivity(model)
            captureNativeLayout("activity")
            compose.onNodeWithTag("SubagentTranscriptMessage:assignment").performScrollTo()
            captureNativeLayout("expanded")
            compose.onNodeWithText("Details").performScrollTo().performClick()
            compose.onNodeWithText("Show assignment").performScrollTo().performClick()
            compose.onNodeWithTag("SubagentFullAssignment").performScrollTo().assertIsDisplayed()
            captureNativeLayout("context")
            compose.onNodeWithText("Close subagent").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .single()
                    .state == "closed"
            }
            compose.onNodeWithText("Close subagent").assertDoesNotExist()
            compose.onNodeWithText("Assignments").performScrollTo().performClick()
            captureNativeLayout("closed")
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    private fun captureNativeLayout(stage: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val prefix = InstrumentationRegistry.getArguments().getString("nativeScreenshotPrefix") ?: return
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(250, 3_000)
        val screenshot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val destination = java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "$prefix-$stage.png")
        destination.outputStream().use { screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        screenshot.recycle()
    }

    @Test
    fun recoveredSameParentPreservesLostAdmissionRetryIdentity() {
        val fixture = ChildTaskFixture().apply { loseSpawnResponse = true }
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        val preferred = mutableStateOf<String?>(null)
        compose.setContent { MaterialTheme { SubagentsLauncher("conversation", preferred.value, {}, model) } }
        try {
            compose.waitUntil(10_000) { !model.state.value.loading }
            compose.onNodeWithText("Subagents", substring = true).performClick()
            compose.onNodeWithText("Task to delegate").performScrollTo().performTextInput("Research")
            compose.onNodeWithText("Delegate").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithText("Subagent name").performScrollTo().performTextInput("Researcher")
            compose.onNodeWithText("Delegate").performScrollTo().performClick()
            compose.waitUntil(10_000) { model.state.value.error != null && !model.state.value.busy }
            compose.runOnIdle { preferred.value = "parent" }
            compose.waitUntil(10_000) { !model.state.value.loading }
            compose.runOnIdle { assertEquals("Research", model.state.value.draft) }
            compose.onNodeWithText("Delegate").performScrollTo().performClick()
            compose.waitUntil(10_000) { fixture.spawnKeys.size == 2 && !model.state.value.busy }
            compose.runOnIdle {
                assertEquals(fixture.spawnKeys[0], fixture.spawnKeys[1])
                assertEquals("Researcher", model.state.value.nameDraft)
            }
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun acknowledgedCloseDisablesFollowupsAndOldApprovalWhenRefreshFails() {
        val fixture = ChildTaskFixture().apply { failRefreshAfterClose = true }
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        compose.setContent { MaterialTheme { SubagentsLauncher("conversation", "parent", {}, model) } }
        try {
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            compose.onNodeWithText("Subagents", substring = true).performClick()
            compose.onNodeWithText("Subagent 1").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.recovery
                    ?.pendingApproval != null
            }
            compose.onNodeWithText("Close subagent").performScrollTo().performClick()
            compose.waitUntil(10_000) { model.state.value.error != null && !model.state.value.busy }
            compose.onNodeWithText("Follow-up for this worker").assertDoesNotExist()
            compose.onNodeWithText("Send follow-up").assertDoesNotExist()
            compose.onNodeWithText("Close subagent").assertDoesNotExist()
            compose.onNodeWithText("Stop current work").assertDoesNotExist()
            compose.onNodeWithText("Approve child").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(
                    "closed",
                    model.state.value.workers
                        .single()
                        .state,
                )
            }
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun acknowledgedSpawnWaitsForCanonicalParentRecoveryBeforeFollowup() {
        val fixture = ChildTaskFixture().apply { spawnWithFailedRefresh = true }
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            model = SubagentsViewModel(fixture, fixture, fixture)
        }
        compose.setContent { MaterialTheme { SubagentsLauncher("conversation", "parent", {}, model) } }
        try {
            compose.waitUntil(10_000) { !model.state.value.loading }
            compose.onNodeWithText("Subagents").performClick()
            compose.onNodeWithText("Task to delegate").performScrollTo().performTextInput("Research")
            compose.onNodeWithText("Delegate").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithText("Subagent name").performScrollTo().performTextInput("Researcher")
            compose.onNodeWithText("Delegate").performScrollTo().performClick()
            compose.waitUntil(10_000) { model.state.value.error != null && !model.state.value.busy }
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Follow-up for this worker"))
            compose
                .onNodeWithText("Follow-up for this worker")
                .assertIsDisplayed()
                .assertIsNotEnabled()
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Send follow-up"))
            compose.onNodeWithText("Send follow-up").assertIsNotEnabled()
            compose.runOnIdle {
                fixture.allowRefreshAfterSpawn = true
                model.selectWorker("child")
            }
            compose.waitUntil(10_000) { !model.state.value.loading && model.state.value.activeDelegatedParentId == "parent" }
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Follow-up for this worker"))
            compose
                .onNodeWithText("Follow-up for this worker")
                .assertIsDisplayed()
                .assertIsEnabled()
                .performTextInput("Continue")
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Send follow-up"))
            compose
                .onNodeWithText("Send follow-up")
                .assertIsDisplayed()
                .assertIsEnabled()
                .performClick()
            compose.waitUntil(10_000) { fixture.followUpId == "child" }
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun childApprovalStopAndCloseRemainDistinctAcrossThemesAndLargeText() {
        val fixture = ChildTaskFixture()
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            model = SubagentsViewModel(fixture, fixture, fixture)
        }
        val dark = mutableStateOf(false)
        val fontScale = mutableStateOf(1f)
        compose.setContent {
            MaterialTheme(colorScheme = if (dark.value) darkColorScheme() else lightColorScheme()) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale.value)) {
                    Box(Modifier.safeDrawingPadding()) { SubagentsLauncher("conversation", "parent", {}, model) }
                }
            }
        }
        try {
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            compose.onNodeWithText("Subagents", substring = true).performClick()
            compose.onNodeWithText("Subagent 1").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.recovery
                    ?.pendingApproval != null
            }
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitUntil(10_000) {
                model.state.value.recovery
                    ?.pendingApproval != null
            }
            compose
                .onNodeWithText("Approve child")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            compose.waitUntil(10_000) { fixture.approved == "child-run:approval" }
            compose.runOnIdle {
                dark.value = true
                fontScale.value = 1.6f
            }
            compose.onNodeWithText("Details").performScrollTo().performClick()
            compose.onNodeWithText("Show frozen instructions").performScrollTo().performClick()
            compose.onNodeWithText("Frozen child instructions").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Stop current work").performScrollTo().performClick()
            compose.waitUntil(10_000) { fixture.stopped == "child-run" }
            compose.runOnIdle { assertEquals("open", fixture.worker.state) }
            compose.onNodeWithText("Close subagent").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .single()
                    .state == "closed"
            }
            compose.runOnIdle {
                assertEquals("child", fixture.closed)
                assertEquals(RunStatus.RUNNING, fixture.parent.status)
            }
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun childTranscriptUsesDisplayPreferencesForSavedAndPartialContent() {
        val fixture =
            ChildTaskFixture().apply {
                savedContent = visibilityContent("Saved")
                partialContent = visibilityContent("Partial")
            }
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        val preferences = mutableStateOf(ChatsUiState(showReasoning = false, showIntermediateMessages = false, showToolInvocations = false))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.safeDrawingPadding()) { SubagentsLauncher("conversation", "parent", {}, model, preferences.value) }
            }
        }
        try {
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            compose.onNodeWithText("Subagents", substring = true).performClick()
            compose.onNodeWithText("Subagent 1").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.messages
                    .isNotEmpty() &&
                    model.state.value.recovery != null
            }
            showCurrentActivity(model)
            listOf("Saved", "Partial").forEach { prefix ->
                val tag = if (prefix == "Saved") "SubagentTranscriptMessage:message-0" else "SubagentPartialResponse"
                compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasTestTag(tag))
                compose.onNodeWithText("$prefix reasoning").assertDoesNotExist()
                compose.onNodeWithText("$prefix progress").assertDoesNotExist()
                compose.onNodeWithText("$prefix-tool", substring = true).assertDoesNotExist()
            }
            compose.runOnIdle { preferences.value = ChatsUiState() }
            listOf("Saved", "Partial").forEach { prefix ->
                val tag = if (prefix == "Saved") "SubagentTranscriptMessage:message-0" else "SubagentPartialResponse"
                compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasTestTag(tag))
                compose.onNode(hasText("Reasoning") and hasAnyAncestor(hasTestTag(tag))).performScrollTo().performClick()
                compose.onNodeWithText("$prefix reasoning").assertExists()
                compose.onNodeWithText("$prefix progress").assertExists()
                compose.onNodeWithText("$prefix-tool", substring = true).assertExists()
            }
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun longHistoryComposesMessagesLazilyAndScrollsToTheLastItem() {
        val fixture = ChildTaskFixture().apply { historyCount = 200 }
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        compose.setContent {
            MaterialTheme {
                Box(
                    Modifier.safeDrawingPadding(),
                ) { SubagentsLauncher("conversation", "parent", {}, model) }
            }
        }
        try {
            compose.waitUntil(10_000) {
                model.state.value.workers
                    .isNotEmpty()
            }
            compose.onNodeWithText("Subagents", substring = true).performClick()
            compose.onNodeWithText("Subagent 1").performScrollTo().performClick()
            compose.waitUntil(10_000) { model.state.value.messages.size == 200 }
            showCurrentActivity(model)
            compose.onNodeWithTag("SubagentTranscriptMessage:message-199").assertDoesNotExist()
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasTestTag("SubagentTranscriptMessage:message-199"))
            compose.onNodeWithTag("SubagentTranscriptMessage:message-199").assertIsDisplayed()
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    private fun showCurrentActivity(model: SubagentsViewModel) {
        compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("All activity"))
        compose.onNodeWithText("All activity").performClick()
        compose.waitUntil(10_000) { !model.state.value.historySelection && !model.state.value.loading }
    }

    private fun visibilityContent(prefix: String) =
        listOf(
            RunContent("text", "$prefix visible"),
            RunContent("reasoning_text", "$prefix reasoning"),
            RunContent("intermediate_text", "$prefix progress"),
            RunContent("tool_invocation", toolInvocationId = "$prefix-tool", functionName = "$prefix-tool", status = "completed"),
        )
}

internal class ChildTaskFixture :
    SubagentRepository,
    RunRepository,
    ConversationRepository {
    var parent = Run("parent", "conversation", RunStatus.RUNNING, triggerMessageId = "question")
    var includeHistoryParent = false
    var freshParent: Run? = null
    var delegationAllowed = true
    var followUpParent: String? = null
    var reuseWorkerAcrossParents = false
    var spawnWithFailedRefresh = false
    var allowRefreshAfterSpawn = false
    var loseSpawnResponse = false
    val spawnKeys = mutableListOf<String>()
    var failRefreshAfterClose = false
    var simulateUncertainPolicy = false
    var delegationReadFails = true
    var delegationWrites = 0
    var followUpId: String? = null
    private var spawned = false
    var savedContent = listOf(RunContent("text", "Canonical child result"))
    var partialContent: List<RunContent> = emptyList()
    var historyCount = 1
    var includeAssignmentMessage = false
    var childRun = Run("child-run", "child-conversation", RunStatus.RUNNING, parentRunId = "parent")
    var childRuns: List<Run>? = null
    var exactMessages: List<ConversationMessage>? = null
    var worker =
        Subagent(
            "child",
            "parent",
            "parent",
            "child-conversation",
            "open",
            1,
            "child-run",
            "child-run",
            model = "fixture-model",
            instructions = "Frozen child instructions",
            sharedContext = "assignment",
        )
    var approved: String? = null
    var stopped: String? = null
    var closed: String? = null
    var approval: PendingRunApproval? =
        PendingRunApproval(
            "approval",
            "Review this child action",
            Json.parseToJsonElement("""[{"toolName":"calculator","providerCallId":"child-call","summary":"Multiply numbers"}]"""),
        )

    override suspend fun uploadParts(
        source: ChatUploadSource,
        maxBytes: Long,
        partBytes: Int,
        onProgress: (ChatUploadProgress) -> Unit,
    ): ChatUploadReceipt = error("Unexpected media upload in the child task dialog.")

    override suspend fun uploadVideo(
        video: ChatUploadSource,
        maxBytes: Long,
    ): String = error("Unexpected video upload in the child task dialog.")

    override suspend fun list(
        parentRunId: String,
        cursor: String?,
    ): SubagentPage =
        SubagentPage(
            if (parentRunId ==
                "history"
            ) {
                if (reuseWorkerAcrossParents) {
                    listOf(worker)
                } else {
                    listOf(
                        worker.copy(
                            id = "old-child",
                            parentRunId = "history",
                            rootRunId = "history",
                            state = "closed",
                            currentRunId = null,
                        ),
                    )
                }
            } else if (loseSpawnResponse ||
                (spawnWithFailedRefresh && !spawned)
            ) {
                emptyList()
            } else {
                listOf(worker)
            },
        )

    override suspend fun get(id: String): Subagent = worker

    override suspend fun runs(
        id: String,
        cursor: String?,
    ): SubagentRunPage = SubagentRunPage(childRuns ?: listOf(childRun))

    override suspend fun spawn(
        parentRunId: String,
        task: String,
        assistantId: String?,
        idempotencyKey: String,
        name: String,
    ): Subagent {
        if (loseSpawnResponse) {
            spawnKeys += idempotencyKey
            error("Lost acknowledgement")
        }
        check(spawnWithFailedRefresh)
        spawned = true
        worker = worker.copy(task = task, name = name)
        return worker
    }

    override suspend fun followUp(
        id: String,
        text: String,
        idempotencyKey: String,
    ): Run {
        check(spawnWithFailedRefresh)
        followUpId = id
        return childRun
    }

    override suspend fun followUpForParent(
        id: String,
        text: String,
        idempotencyKey: String,
        parentRunId: String,
    ): Run {
        if (freshParent == null) return followUp(id, text, idempotencyKey)
        check(delegationAllowed && parentRunId == freshParent?.id)
        followUpId = id
        followUpParent = parentRunId
        return childRun.copy(parentRunId = parentRunId)
    }

    override suspend fun close(id: String): Subagent {
        closed = id
        worker = worker.copy(state = "closed", currentRunId = null)
        return worker
    }

    override suspend fun list(conversationId: String): List<Run> {
        check(
            (!spawnWithFailedRefresh || !spawned || allowRefreshAfterSpawn) && (!failRefreshAfterClose || closed == null),
        ) { "Refresh offline" }
        return listOfNotNull(freshParent, parent) +
            if (includeHistoryParent) {
                listOf(
                    parent.copy(id = "history", triggerMessageId = null, status = RunStatus.COMPLETED),
                )
            } else {
                emptyList()
            }
    }

    override suspend fun subagentParents(conversationId: String): List<Run> = list(conversationId).filter { it.id != freshParent?.id }

    override suspend fun run(id: String): Run = listOfNotNull(freshParent, parent).firstOrNull { it.id == id } ?: childRun

    override suspend fun recovery(id: String): RunRecovery =
        RunRecovery(childRuns?.firstOrNull { it.id == id } ?: childRun, 1, partialContent, approval.takeIf { id == childRun.id })

    override suspend fun create(request: NewRun): Run = error("Not used")

    override fun events(
        id: String,
        afterSequence: Long?,
    ): Flow<RunEvent> = emptyFlow()

    override suspend fun pendingRunId(): String? = "parent"

    override suspend fun pendingRunId(conversationId: String): String? =
        listOfNotNull(freshParent, parent, childRun).firstOrNull { it.conversationId == conversationId && !it.isTerminal }?.id

    override suspend fun cancel(id: String) {
        stopped = id
        childRun = childRun.copy(status = RunStatus.CANCELLED)
    }

    override suspend fun approve(
        id: String,
        approvalRequestId: String,
    ) {
        approved = "$id:$approvalRequestId"
        approval = null
    }

    override suspend fun reject(
        id: String,
        approvalRequestId: String,
    ) = error("Not used")

    override suspend fun effectiveDelegationEnabled(id: String) = delegationAllowed

    override suspend fun conversations(): List<ConversationSummary> = emptyList()

    override suspend fun conversation(id: String): ConversationSummary {
        check(simulateUncertainPolicy && !delegationReadFails) { "Offline" }
        return ConversationSummary(
            id,
            "Fixture",
            "fixture-model",
            null,
            null,
            false,
            null,
            null,
            null,
            null,
            delegationEnabled = true,
        )
    }

    override suspend fun create(request: NewConversation): ConversationSummary = error("Not used")

    override suspend fun messages(
        id: String,
        includeIntermediate: Boolean,
    ): List<ConversationMessage> =
        exactMessages ?: (
            if (includeAssignmentMessage) {
                listOf(
                    ConversationMessage(
                        "assignment",
                        0,
                        "user",
                        null,
                        listOf(RunContent("text", worker.task)),
                        null,
                        id,
                    ),
                )
            } else {
                emptyList()
            }
        ) +
            List(historyCount) { index ->
                ConversationMessage(
                    "message-$index",
                    (index + 1).toLong(),
                    "assistant",
                    null,
                    if (historyCount > 1) listOf(RunContent("text", "History message $index")) else savedContent,
                    null,
                    id,
                )
            }

    override suspend fun markRead(
        id: String,
        throughSequence: Long?,
    ) = error("Not used")

    override suspend fun updateWorkUpdates(
        id: String,
        value: WorkUpdates,
    ) = error("Not used")

    override suspend fun chatDefaults() = ChatDefaults(false, false)

    override suspend fun updateFresh(
        id: String,
        fresh: Boolean,
    ) = error("Not used")

    override suspend fun updateInstructions(
        id: String,
        instructions: String,
    ) = error("Not used")

    override suspend fun updateDelegation(
        id: String,
        enabled: Boolean,
    ) {
        check(simulateUncertainPolicy)
        delegationWrites += 1
        error("Lost acknowledgement")
    }

    override suspend fun delete(id: String) = error("Not used")

    override suspend fun rename(
        id: String,
        title: String,
    ) = error("Not used")
}
