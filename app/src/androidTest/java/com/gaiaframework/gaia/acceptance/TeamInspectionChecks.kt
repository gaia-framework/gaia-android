package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.domain.chat.RunInspectionRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import java.io.File

internal class TeamInspectionChecks(
    private val compose: ComposeContentTestRule,
) {
    private val args = InstrumentationRegistry.getArguments()
    private val fixture = args.getString("teamInspectionBridge") == null
    private val details = compose.onNodeWithTag("inspection-details")

    fun verify() {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("Inspect conversation").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Inspect conversation").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("conversation-turns").fetchSemanticsNodes().isNotEmpty() }
        val wide = compose.onAllNodesWithTag("conversation-totals").fetchSemanticsNodes().isNotEmpty()
        val list = compose.onNodeWithTag(if (wide) "conversation-totals" else "conversation-turns")
        list.performScrollToNode(hasText("Agent teams"))
        compose.onNodeWithText("Agent teams").performClick()
        list.performScrollToNode(hasText("Inspect team run"))
        capture("conversation")
        compose.onAllNodesWithText("Inspect team run")[0].performClick()
        awaitTeam()
        capture("overview")
        reveal("Task dependencies").performClick()
        val reviewTask = if (fixture) "review" else args.getString("teamInspectionReviewTask")
        if (reviewTask != null) verifyHistory(reviewTask)
        capture("tasks")
        reveal("Task dependencies").performClick()
        reveal("Team usage and cost").performClick()
        reveal("Team total")
        capture("usage")
        if (fixture) {
            reveal("Worker 1 · Writer · 2 attempts")
            reveal("Task · review · Current role · Reviewer · 1 attempt")
            reveal("Requested revisions · 1 attempt")
            reveal("Budget allowances").performClick()
            reveal("16 remaining")
        }
        reveal("Peer messages").performClick()
        if (fixture) {
            reveal("Retrieval latency")
            compose.onNodeWithText("hidden note").assertDoesNotExist()
        }
        capture("peers")
        verifyAttempt()
        compose.onNodeWithContentDescription("Back to conversation").performClick()
        compose.onNodeWithContentDescription("Refresh conversation").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close inspector").performClick()
    }

    private fun verifyHistory(task: String) {
        reveal("$task · Accepted").performClick()
        reveal("Review history")
        if (fixture) {
            reveal("Dependency wait")
            reveal("Task · Blocked · User")
            reveal("Attempt 1 · Blocked · Lead")
            reveal("Attempt 1 · Accepted · User")
        }
        capture("reviews")
        reveal("$task · Accepted").performClick()
    }

    private fun verifyAttempt() {
        reveal("Worker timeline").performClick()
        val label = "${args.getString("teamInspectionTask") ?: "draft"} · Attempt ${args.getString("teamInspectionAttempt") ?: "1"}"
        reveal(label)
        capture("timeline")
        reveal(label).performClick()
        if (fixture) reveal("Revision requested")
        val childAction = "Inspect child run · $label"
        reveal(childAction)
        capture("attempt")
        reveal(childAction).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Elapsed").fetchSemanticsNodes().isNotEmpty() }
        if (fixture) compose.onNodeWithText("Original worker").assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous run").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(childAction).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(childAction).assertIsDisplayed()
    }

    suspend fun verifyExport(
        inspection: RunInspectionRepository,
        conversation: String,
    ) {
        val owner = requireNotNull(inspection.sessions.first())
        val turn = inspection.inspectConversation(owner, conversation, null).turns.first { it.team != null }
        val sample = JSONObject(inspection.sample(owner, turn.runId))
        val summary = sample.getJSONObject("team")
        assertEquals(turn.team?.attempts, summary.getInt("attempts"))
        assertFalse(summary.has("assignments"))
        assertFalse(sample.toString().contains("hidden note"))
        assertFalse(sample.toString().contains(JSONObject.quote(turn.runId)))
    }

    private fun awaitTeam() {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("inspection-details").fetchSemanticsNodes().isNotEmpty() }
        reveal("Agent team")
    }

    private fun reveal(label: String) =
        compose.onNodeWithText(label).let {
            details.performScrollToNode(hasText(label))
            it.performScrollTo().assertIsDisplayed()
        }

    private fun capture(stage: String) {
        val prefix = args.getString("nativeScreenshotPrefix") ?: return
        require(prefix.matches(Regex("[a-zA-Z0-9_-]+")))
        val runner = InstrumentationRegistry.getInstrumentation()
        compose.mainClock.advanceTimeBy(400L)
        compose.waitForIdle()
        runner.uiAutomation.waitForIdle(250, 3_000)
        val bitmap = checkNotNull(runner.uiAutomation.takeScreenshot())
        val file = File(runner.targetContext.getExternalFilesDir(null), "$prefix-$stage.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
