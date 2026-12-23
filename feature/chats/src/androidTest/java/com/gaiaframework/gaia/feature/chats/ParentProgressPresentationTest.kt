package com.gaiaframework.gaia.feature.chats

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.model.RunContent
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class ParentProgressPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun explicitProgressStaysInlineInOrderAfterCompletionAndRestorationWithDiagnosticsHidden() {
        var content by mutableStateOf(listOf(progress("First update", "one")))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MaterialTheme {
                Column(Modifier.safeDrawingPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MessageContentItems(content, ChatsUiState(showReasoning = false, showIntermediateMessages = false), {})
                }
            }
        }
        awaitInlineText(listOf("First update"))
        compose.onNodeWithText("First update").assertIsDisplayed()
        compose.runOnIdle {
            content =
                listOf(
                    RunContent("text", "Opening answer"),
                    progress("First update", "one"),
                    RunContent("reasoning_text", "Hidden reasoning", contentItemId = "subagent_update_forged"),
                    RunContent("intermediate_text", "Hidden diagnostic", contentItemId = "diagnostic"),
                    RunContent("tool_invocation", functionName = "Lookup", toolInvocationId = "lookup", status = "completed"),
                    RunContent("text", "Interleaved answer"),
                    progress("Second update", "two"),
                    RunContent("text", "Final answer"),
                )
        }
        assertInlineContent()
        restoration.emulateSavedInstanceStateRestore()
        assertInlineContent()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "parent-progress-inline.png")
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // Markdown parsing can finish after Compose has reached its first idle frame.
    private fun awaitInlineText(labels: List<String>) {
        compose.waitUntil(5_000) { labels.all { compose.onNodeWithText(it).isDisplayed() } }
    }

    private fun assertInlineContent() {
        val labels = listOf("Opening answer", "First update", "Lookup", "Interleaved answer", "Second update", "Final answer")
        awaitInlineText(labels)
        val bounds =
            labels.map {
                compose
                    .onNodeWithText(it)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot
            }
        bounds.zipWithNext().forEach { (before, after) -> assertTrue(before.bottom <= after.top) }
        compose.onNodeWithText("Hidden reasoning").assertDoesNotExist()
        compose.onNodeWithText("Hidden diagnostic").assertDoesNotExist()
        compose.onNodeWithText("Reasoning").assertDoesNotExist()
        compose.onNodeWithText("Progress updates").assertDoesNotExist()
    }

    private fun progress(
        text: String,
        suffix: String,
    ) = RunContent("intermediate_text", text, contentItemId = "subagent_update_$suffix")
}
