package com.gaiaframework.gaia.feature.chats

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Retained-worker identity and exact assignment history, using provider-free domain fixtures. */
@RunWith(AndroidJUnit4::class)
class SubagentOverviewAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun conversationShowsOneWorkerAndDistinctAssignmentOutcomes() {
        val model = openOverview()
        try {
            compose.onAllNodesWithTag("SubagentOverviewWorker:child").assertCountEquals(1)
            compose.onNodeWithTag("SubagentOverviewWorker:child").assertTextContains("Authentication reviewer")
            compose.onNodeWithTag("SubagentOverviewWorker:child").assertTextContains("Current assignment")
            compose.onNodeWithTag("SubagentOverviewWorker:child").assertTextContains("Working")
            compose.onNodeWithTag("SubagentParent:history").assertDoesNotExist()
            capture("overview")
            compose.onNodeWithTag("SubagentOverviewWorker:child").performClick()
            compose.waitUntil(10_000) { model.state.value.runs.size == 2 }
            scrollTo(hasText("Assignments"))
            compose.onNodeWithText("Assignments").performClick()
            scrollTo(hasTestTag("SubagentAssignment:earlier"))
            compose.onNodeWithTag("SubagentAssignment:earlier").assertTextContains("Completed")
            compose.onNodeWithTag("SubagentAssignment:earlier").assertTextContains("Earlier assignment result")
            capture("assignment-history")
            scrollTo(hasTestTag("SubagentAssignment:latest"))
            compose.onNodeWithTag("SubagentAssignment:latest").assertTextContains("Running")
            compose
                .onNodeWithTag(
                    "SubagentAssignment:latest",
                ).assertTextContains("Result will appear when the work finishes.")
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun historicalSelectionKeepsCurrentWorkerStateAndPreservesUnsentDraft() {
        val model = openOverview()
        try {
            compose.onNodeWithTag("SubagentOverviewWorker:child").performClick()
            compose.waitUntil(10_000) { model.state.value.runs.size == 2 }
            compose.runOnIdle { model.draftChanged("Unsent preserved follow-up") }
            scrollTo(hasText("Assignments"))
            compose.onNodeWithText("Assignments").performClick()
            scrollTo(hasTestTag("SubagentAssignment:earlier"))
            compose.onNodeWithTag("SubagentAssignment:earlier").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.recovery
                    ?.run
                    ?.id == "earlier"
            }
            scrollTo(hasTestTag("SubagentOverviewWorker:child"))
            compose.onNodeWithTag("SubagentOverviewWorker:child").assertTextContains("Working")
            scrollTo(hasText("← Back to all activity"))
            compose.onNodeWithText("← Back to all activity").assertIsDisplayed()
            compose.onNodeWithText("Stop current work").assertDoesNotExist()
            capture("selected-history")
            scrollTo(hasText("Earlier assignment result"))
            compose.onNodeWithText("Earlier assignment result").assertIsDisplayed()
            compose.onNodeWithText("Newer output must stay current").assertDoesNotExist()
            compose.onNodeWithText("Send follow-up").assertDoesNotExist()
            scrollTo(hasText("All activity"))
            compose.onNodeWithText("All activity").performClick()
            compose.waitUntil(10_000) {
                !model.state.value.historySelection &&
                    model.state.value.recovery
                        ?.run
                        ?.id == "latest"
            }
            compose.runOnIdle { assertEquals("Unsent preserved follow-up", model.state.value.draft) }
            scrollTo(hasText("Send follow-up"))
            compose.onNodeWithText("Send follow-up").assertIsEnabled()
            scrollTo(hasText("Back to subagents"))
            compose.onNodeWithText("Back to subagents").performClick()
            compose.onAllNodesWithTag("SubagentOverviewWorker:child").assertCountEquals(1)
            compose.onNodeWithTag("SubagentOverviewWorker:child").performClick()
            compose.waitUntil(10_000) {
                model.state.value.recovery
                    ?.run
                    ?.id == "latest"
            }
            compose.runOnIdle { assertEquals("Unsent preserved follow-up", model.state.value.draft) }
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    @Test
    fun messageEntryUsesTheSameWorkerCardAndFocusesOriginalAssignment() {
        val model = openOverview()
        try {
            compose.runOnIdle { model.setInspectorOpen(true, conversationOverview = true, focusedParentRunId = "history") }
            compose.onAllNodesWithTag("SubagentOverviewWorker:child").assertCountEquals(1)
            compose.onNodeWithTag("SubagentParent:history").assertDoesNotExist()
            compose.onNodeWithTag("SubagentOverviewWorker:child").performClick()
            compose.waitUntil(10_000) { model.state.value.selectedRunId == "earlier" }
            compose.onNodeWithTag("SubagentTranscriptMessage:earlier-input").assertIsDisplayed()
            compose.onNodeWithText("← Back to all activity").assertDoesNotExist()
            scrollTo(hasText("Earlier assignment result"))
            compose.onNodeWithText("Earlier assignment result").assertIsDisplayed()
            scrollTo(hasText("Newer output must stay current"))
            compose.onNodeWithText("Newer output must stay current").assertIsDisplayed()
            scrollTo(hasText("Assignments"))
            compose.onNodeWithText("Assignments").performClick()
            scrollTo(hasTestTag("SubagentAssignment:latest"))
            compose.onNodeWithTag("SubagentAssignment:latest").assertExists()
        } finally {
            compose.runOnIdle { model.stopObserving() }
        }
    }

    private fun openOverview(): SubagentsViewModel {
        val fixture = overviewFixture()
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(fixture, fixture, fixture) }
        compose.setContent { GaiaTheme { SubagentsLauncher("conversation", null, {}, model) } }
        compose.waitUntil(10_000) { model.state.value.taskGroups.size == 2 }
        compose.onNodeWithText("Subagents", substring = true).performClick()
        return model
    }

    private fun overviewFixture() =
        ChildTaskFixture().apply {
            includeHistoryParent = true
            reuseWorkerAcrossParents = true
            approval = null
            worker =
                worker.copy(
                    name = "Authentication reviewer",
                    task = "Current assignment",
                    assignment = "Original assignment",
                    parentConversationId = "conversation",
                    currentRunId = "latest",
                    latestRunId = "latest",
                    currentRunStatus = "running",
                )
            childRun =
                Run(
                    "latest",
                    "child-conversation",
                    RunStatus.RUNNING,
                    triggerMessageId = "latest-input",
                    parentRunId = "parent",
                    createdAt = "2026-10-24T20:01:00Z",
                )
            childRuns =
                listOf(
                    Run(
                        "earlier",
                        "child-conversation",
                        RunStatus.COMPLETED,
                        triggerMessageId = "earlier-input",
                        resultMessageId = "earlier-result",
                        parentRunId = "history",
                        createdAt = "2026-10-24T20:00:00Z",
                        completedAt = "2026-10-24T20:00:06Z",
                    ),
                    childRun,
                )
            exactMessages =
                listOf(
                    ConversationMessage(
                        "earlier-input",
                        0,
                        "user",
                        null,
                        listOf(RunContent("text", "Inspect the earlier authentication findings.")),
                        null,
                        "child-conversation",
                    ),
                    ConversationMessage(
                        "earlier-result",
                        1,
                        "assistant",
                        null,
                        listOf(RunContent("text", "Earlier assignment result")),
                        null,
                        "child-conversation",
                    ),
                    ConversationMessage(
                        "latest-input",
                        2,
                        "user",
                        null,
                        listOf(RunContent("text", "Use the retained findings to inspect the current issue.")),
                        null,
                        "child-conversation",
                    ),
                    ConversationMessage(
                        "latest-output",
                        3,
                        "assistant",
                        null,
                        listOf(RunContent("text", "Newer output must stay current")),
                        null,
                        "child-conversation",
                        runId = "latest",
                    ),
                )
        }

    private fun scrollTo(matcher: androidx.compose.ui.test.SemanticsMatcher) {
        compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(matcher)
    }

    private fun capture(stage: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val prefix = InstrumentationRegistry.getArguments().getString("nativeScreenshotPrefix") ?: return
        compose.waitForIdle()
        // Compose cannot capture a dialog window below API 28; retain the full-window capture there.
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val content = compose.onNodeWithTag("SubagentInspectorList").captureToImage().asAndroidBitmap()
            val rendered = java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "$prefix-$stage-compose.png")
            rendered.outputStream().use { content.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        instrumentation.uiAutomation.waitForIdle(250, 3_000)
        val screenshot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val file = java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "$prefix-$stage.png")
        file.outputStream().use { screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        screenshot.recycle()
    }
}
