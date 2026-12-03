package com.gaiaframework.gaia

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.GaiaCopyButton
import com.gaiaframework.gaia.feature.shell.AdaptiveShell
import com.gaiaframework.gaia.feature.shell.TopLevelDestination
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChatActionsPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightCopyPreservesCompleteMultilineText() = copy(false)

    @Test fun darkCopyPreservesCompleteMultilineText() = copy(true)

    private fun copy(dark: Boolean) {
        val text = "**Complete message**\n" + "A paragraph with punctuation and symbols.\n\n".repeat(60) + "Final line."
        compose.setContent { GaiaTheme(darkTheme = dark, dynamicColor = false) { GaiaCopyButton(text) } }
        compose.onNodeWithContentDescription("Copy message").assertIsDisplayed().performClick()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val clipboard = instrumentation.targetContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            assertEquals(
                text,
                clipboard.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
        }
    }

    @Test fun conversationKeepsRailOrRestoresBottomBarWithoutRecreatingContent() {
        compose.setContent {
            GaiaTheme(dynamicColor = false) {
                var detail by remember { mutableStateOf(false) }
                AdaptiveShell(TopLevelDestination.CHATS, {}, hideBottomNavigation = detail) {
                    var draft by remember { mutableStateOf("") }
                    Column {
                        OutlinedTextField(draft, { draft = it }, label = { Text("Draft") })
                        Button(onClick = { detail = !detail }) {
                            Text(if (detail) "Back to chats" else "Open conversation")
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Home").assertIsDisplayed()
        val home = compose.onNodeWithText("Home")
        val draftField = compose.onNodeWithText("Draft")
        val usesRail = home.getUnclippedBoundsInRoot().right <= draftField.getUnclippedBoundsInRoot().left
        draftField.performTextReplacement("Keep this draft")
        compose.onNodeWithText("Open conversation").performClick()
        if (usesRail) home.assertIsDisplayed() else home.assertIsNotDisplayed()
        compose.onNodeWithText("Keep this draft").assertIsDisplayed()
        compose.onNodeWithText("Back to chats").performClick()
        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.onNodeWithText("Keep this draft").assertIsDisplayed()
    }
}
