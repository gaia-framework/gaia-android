package com.gaiaframework.gaia

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.feature.chats.SubagentsDialog
import com.gaiaframework.gaia.feature.chats.SubagentsViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Read-only, provider-free canonical fixture; its disposable access token remains in memory. */
@RunWith(AndroidJUnit4::class)
class NativeRetainedOverviewAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun oneCanonicalWorkerRetainsItsObservedAssignments() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("subagentsRetainedBridge")
        val conversation = args.getString("subagentsConversation")
        val worker = args.getString("subagentsWorker")
        val expected = args.getString("subagentsExpectedAssignments")?.toIntOrNull() ?: 3
        assumeTrue("Explicit disposable retained fixture required", bridge != null && conversation != null && worker != null)
        val fixture =
            runBlocking {
                NativeImageLiveFixture.create(instrumentation.targetContext, checkNotNull(bridge), "azure/gpt-6.1-sol", emptyList())
            }
        lateinit var model: SubagentsViewModel
        instrumentation.runOnMainSync { model = fixture.subagentsViewModel() }
        compose.setContent { MaterialTheme { SubagentsDialog(checkNotNull(conversation), null, {}, {}, model) } }
        try {
            compose.waitUntil(60_000) { !model.state.value.loading && model.state.value.taskGroups.size == expected }
            val tag = "SubagentOverviewWorker:$worker"
            compose.onAllNodesWithTag(tag).assertCountEquals(1)
            compose.onNodeWithTag(tag).assertTextContains("Authentication reviewer")
            compose.onNodeWithTag(tag).assertTextContains("Completed")
            compose.onNodeWithTag(tag).assertTextContains("Retained in this conversation and available for another assignment.")
            capture("overview")
            compose.onNodeWithTag(tag).performClick()
            compose.waitUntil(60_000) { !model.state.value.loading && model.state.value.runs.size == expected }
            assertEquals(
                expected,
                model.state.value.runs
                    .map { it.parentRunId }
                    .distinct()
                    .size,
            )
            compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasText("Assignments"))
            compose.onNodeWithText("Assignments").performClick()
            model.state.value.runs.forEach { run ->
                compose.onNodeWithTag("SubagentInspectorList").performScrollToNode(hasTestTag("SubagentAssignment:${run.id}"))
            }
            capture("history")
        } finally {
            instrumentation.runOnMainSync { model.stopObserving() }
            fixture.close()
        }
    }

    private fun capture(stage: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.waitForIdle(250, 3_000)
        val screenshot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        java.io
            .File(instrumentation.targetContext.getExternalFilesDir(null), "worker-overview-canonical-$stage.png")
            .outputStream()
            .use { screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        screenshot.recycle()
    }
}
