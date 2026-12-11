package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.ChatTimelinePosition
import com.gaiaframework.gaia.core.ui.ChatTimelineViewport
import com.gaiaframework.gaia.core.ui.ReasoningDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatScrollPresentationTest {
    @get:Rule val compose = createComposeRule()
    private val latest = "Scroll to latest message"

    @Test fun citationWaitsForLoadedHistoryAndKeepsAnOlderMessageVisible() {
        var ready by mutableStateOf(false)
        var count by mutableIntStateOf(60)
        compose.setContent {
            GaiaTheme {
                ChatTimelineViewport(
                    "chat",
                    ready,
                    Modifier.height(300.dp),
                    position = ChatTimelinePosition(anchorIndex = 4.takeIf { ready }, anchorKey = "message-4"),
                ) {
                    if (ready) {
                        items(count) { Text("Message $it", Modifier.height(68.dp)) }
                    } else {
                        item { Text("Loading messages") }
                    }
                }
            }
        }
        compose.onNodeWithText("Loading messages").assertIsDisplayed()
        compose.runOnIdle { ready = true }
        compose.onNodeWithText("Message 4").assertIsDisplayed()
        compose.runOnIdle { count += 2 }
        compose.onNodeWithText("Message 4").assertIsDisplayed()
        compose.onNodeWithContentDescription(latest).performClick()
        compose.onNodeWithText("Message 61").assertIsDisplayed()
    }

    @Test fun incomingMessagesPreserveReadingPositionAndArrowReturnsToEnd() {
        var count by mutableIntStateOf(30)
        compose.setContent {
            GaiaTheme {
                Column(Modifier.width(320.dp)) {
                    ChatTimelineViewport("chat", true, Modifier.height(360.dp).testTag("timeline")) {
                        items(count, key = { it }) { Text("History $it", Modifier.height(72.dp).testTag("history-$it")) }
                        item { Text("End $count") }
                    }
                    Text("Message composer", Modifier.height(56.dp))
                }
            }
        }
        compose.onNodeWithText("End 30").assertIsDisplayed()
        compose.onNodeWithTag("timeline").performTouchInput { swipeDown() }
        compose.onNodeWithContentDescription(latest).assertIsDisplayed()
        val before = firstVisibleHistory()
        compose.runOnIdle { count += 2 }
        compose.waitForIdle()
        val after = firstVisibleHistory()
        assertEquals(before.first, after.first)
        assertEquals(before.second, after.second, 1f)
        val arrowBounds = compose.onNodeWithContentDescription(latest).fetchSemanticsNode().boundsInRoot
        val composerBounds = compose.onNodeWithText("Message composer").fetchSemanticsNode().boundsInRoot
        assertTrue(arrowBounds.bottom <= composerBounds.top)
        compose.onNodeWithContentDescription(latest).performClick()
        compose.onNodeWithText("End 32").assertIsDisplayed()
        compose.onNodeWithContentDescription(latest).assertDoesNotExist()
    }

    @Test fun tallStreamingMessageFollowsItsEndUntilReaderScrollsUp() {
        var lines by mutableIntStateOf(45)
        compose.setContent {
            GaiaTheme(darkTheme = true) {
                ChatTimelineViewport("chat", true, Modifier.width(320.dp).height(360.dp).testTag("timeline")) {
                    item(key = "stream") {
                        Column {
                            Text((1..lines).joinToString("\n") { "Stream line $it" })
                            Text("Stream end $lines")
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Stream end 45").assertIsDisplayed()
        compose.runOnIdle { lines += 10 }
        compose.onNodeWithText("Stream end 55").assertIsDisplayed()
        compose.onNodeWithTag("timeline").performTouchInput { swipeDown() }
        compose.onNodeWithContentDescription(latest).assertIsDisplayed()
        compose.runOnIdle { lines += 10 }
        compose.onNodeWithContentDescription(latest).assertIsDisplayed()
        compose.onNodeWithContentDescription(latest).performClick()
        compose.onNodeWithText("Stream end 65").assertIsDisplayed()
    }

    @Test fun expandingReasoningDoesNotJumpPastTheNewContent() {
        compose.setContent {
            GaiaTheme {
                ChatTimelineViewport("chat", true, Modifier.width(320.dp).height(360.dp)) {
                    item { ReasoningDetails("Detailed reasoning.\n\n".repeat(60)) }
                    item { Text("Final answer") }
                }
            }
        }
        compose.onNodeWithText("Reasoning").performClick()
        // Markdown parsing is asynchronous and is not covered by Compose's idle detection.
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription(latest).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Reasoning").assertIsDisplayed()
        compose.onNodeWithContentDescription(latest).assertIsDisplayed()
        compose.onNodeWithContentDescription(latest).performClick()
        compose.onNodeWithText("Final answer").assertIsDisplayed()
    }

    @Test fun pausedReadingPositionSurvivesRestorationAndNewChatStartsAtLatest() {
        var conversation by mutableStateOf("one")
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            GaiaTheme {
                ChatTimelineViewport(conversation, true, Modifier.width(320.dp).height(360.dp).testTag("timeline")) {
                    items(30, key = { it }) { Text("History $it", Modifier.height(72.dp).testTag("history-$it")) }
                    item { Text("Latest $conversation") }
                }
            }
        }
        compose.onNodeWithTag("timeline").performTouchInput { swipeDown() }
        val before = firstVisibleHistory()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithContentDescription(latest).assertIsDisplayed()
        val after = firstVisibleHistory()
        assertEquals(before.first, after.first)
        assertEquals(before.second, after.second, 1f)
        compose.runOnIdle { conversation = "two" }
        compose.onNodeWithText("Latest two").assertIsDisplayed()
        compose.onNodeWithContentDescription(latest).assertDoesNotExist()
    }

    @Test fun sendingWhileReadingHistoryReturnsToLatest() {
        var request by mutableIntStateOf(0)
        compose.setContent {
            GaiaTheme {
                ChatTimelineViewport(
                    "chat",
                    true,
                    Modifier.width(320.dp).height(360.dp).testTag("timeline"),
                    ChatTimelinePosition(request),
                ) {
                    items(30, key = { it }) { Text("History $it", Modifier.height(72.dp).testTag("history-$it")) }
                    item { Text("Latest") }
                }
            }
        }
        compose.onNodeWithTag("timeline").performTouchInput { swipeDown() }
        compose.onNodeWithContentDescription(latest).assertIsDisplayed()
        compose.runOnIdle { request++ }
        compose.onNodeWithText("Latest").assertIsDisplayed()
    }

    @Test fun delayedMessagesDoNotClampTheRestoredHistoryPosition() {
        delayedHistoryRestoration(waitForLoadingLayout = false)
    }

    @Test fun measuredLoadingPlaceholderDoesNotClampTheRestoredHistoryPosition() {
        delayedHistoryRestoration(waitForLoadingLayout = true)
    }

    private fun delayedHistoryRestoration(waitForLoadingLayout: Boolean) {
        var ready by mutableStateOf(true)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            GaiaTheme {
                // Match ConversationTimeline: one immutable snapshot drives readiness and content.
                val historyReady = ready
                ChatTimelineViewport("chat", historyReady, Modifier.width(320.dp).height(360.dp).testTag("timeline")) {
                    if (historyReady) {
                        items(30, key = { it }) { Text("History $it", Modifier.height(72.dp).testTag("history-$it")) }
                        item { Text("Latest") }
                    } else {
                        item { Text("Loading history") }
                    }
                }
            }
        }
        compose.onNodeWithText("Latest").assertIsDisplayed()
        compose.onNodeWithTag("timeline").performTouchInput { swipeDown() }
        val before = firstVisibleHistory()
        // Save the populated viewport, then restore while only the loading row exists.
        compose.runOnIdle { ready = false }
        if (waitForLoadingLayout) compose.onNodeWithText("Loading history").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Loading history").assertIsDisplayed()
        compose.runOnIdle { ready = true }
        compose.onNodeWithContentDescription(latest).assertIsDisplayed()
        val after = firstVisibleHistory()
        assertEquals(before.first, after.first)
        assertEquals(before.second, after.second, 1f)
    }

    @Test fun manuallyReturningToLatestResumesFollowingNewMessages() {
        var count by mutableIntStateOf(8)
        compose.setContent {
            GaiaTheme {
                ChatTimelineViewport("chat", true, Modifier.width(320.dp).height(360.dp).testTag("timeline")) {
                    items(count, key = { it }) { Text("History $it", Modifier.height(72.dp)) }
                    item { Text("Latest $count") }
                }
            }
        }
        compose.onNodeWithText("Latest 8").assertIsDisplayed()
        compose.onNodeWithTag("timeline").performTouchInput { swipeDown() }
        compose.onNodeWithContentDescription(latest).assertIsDisplayed()
        compose.onNodeWithTag("timeline").performTouchInput { swipeUp() }
        compose.onNodeWithText("Latest 8").assertIsDisplayed()
        compose.onNodeWithContentDescription(latest).assertDoesNotExist()
        compose.runOnIdle { count++ }
        compose.onNodeWithText("Latest 9").assertIsDisplayed()
    }

    private fun firstVisibleHistory(): Pair<String, Float> {
        val viewport = compose.onNodeWithTag("timeline").fetchSemanticsNode().boundsInRoot
        val history = SemanticsMatcher("history") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("history-") == true }
        val node =
            compose.onAllNodes(history).fetchSemanticsNodes().first {
                it.boundsInRoot.bottom > viewport.top && it.boundsInRoot.top < viewport.bottom
            }
        return node.config[SemanticsProperties.TestTag] to node.boundsInRoot.top
    }
}
