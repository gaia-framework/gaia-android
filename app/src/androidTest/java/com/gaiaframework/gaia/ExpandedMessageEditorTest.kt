package com.gaiaframework.gaia

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.GaiaMessageInput
import com.gaiaframework.gaia.core.ui.MessageInputActions
import com.gaiaframework.gaia.core.ui.MessageInputState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/** Silent fixtures exercise the actual shared composer; no run, media or provider is created. */
class ExpandedMessageEditorTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(DockedKeyboardRule()).around(compose)

    @Test fun lightEditorRetainsEditsSelectionAndAttachments() = editor(false, 1f)

    @Test fun darkLargeEditorRetainsEditsSelectionAndAttachments() = editor(true, 2f)

    private fun editor(
        dark: Boolean,
        scale: Float,
    ) {
        val initial = "First paragraph.\n\nSecond paragraph."
        val sent = mutableListOf<String>()
        var text by mutableStateOf(initial)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    GaiaMessageInput(
                        MessageInputState(text, false, text.isNotBlank(), attachmentCount = 2),
                        MessageInputActions({ text = it }, { sent += text }, {}, {}),
                    )
                }
            }
        }
        compose.onNodeWithText("Message GAIA").performTextInputSelection(TextRange(0, 5))
        closeSoftKeyboard()
        compose.onNodeWithContentDescription("Expand message").performClick()
        compose
            .onNodeWithTag(
                "expanded-message-input",
            ).assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, 5)))
        compose.onNodeWithTag("expanded-message-input").performTextInput("Edited")
        compose.onNodeWithTag("expanded-message-input").assertHeightIsAtLeast(48.dp)
        expandedSend().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Collapse message").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        val edited = "Edited paragraph.\n\nSecond paragraph."
        compose.waitUntil(10_000) { dockedKeyboardVisible() }
        compose.onNodeWithTag("expanded-message-input").performTextInputSelection(TextRange(7, 16))
        assertExpandedSelection(TextRange(7, 16))
        closeEditorKeyboard()
        compose.waitUntil(10_000) { !dockedKeyboardVisible() }
        assertExpandedSelection(TextRange(7, 16))

        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("expanded-message-editor").assertIsDisplayed()
        compose.waitUntil(10_000) { dockedKeyboardVisible() }
        compose
            .onNodeWithTag(
                "expanded-message-input",
            ).assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(7, 16)))
        compose.onNodeWithText("2 attachments selected").assertIsDisplayed()
        closeEditorKeyboard()
        compose.waitUntil(10_000) { !dockedKeyboardVisible() }

        compose.onNodeWithContentDescription("Collapse message").performClick()
        compose.onNodeWithTag("expanded-message-editor").assertDoesNotExist()
        compose
            .onNodeWithText(
                "Message GAIA",
            ).assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(7, 16)))
        compose.runOnIdle {
            assertEquals(edited, text)
            assertTrue(sent.isEmpty())
        }
        compose.onNodeWithContentDescription("Expand message").performClick()
        expandedSend().performClick()
        compose.onNodeWithTag("expanded-message-editor").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(edited), sent) }
    }

    @Test fun backKeepsDraftAndEmptyEditorCannotSend() {
        var text by mutableStateOf("First line\nSecond line\nThird line")
        val sent = mutableListOf<String>()
        compose.setContent {
            GaiaTheme {
                GaiaMessageInput(
                    MessageInputState(text, false, text.isNotBlank()),
                    MessageInputActions({ text = it }, { sent += text }, {}, {}),
                )
            }
        }
        compose.onNodeWithContentDescription("Expand message").performClick()
        compose.onNodeWithTag("expanded-message-input").performTextReplacement("")
        expandedSend().assertIsNotEnabled()
        compose.onNodeWithTag("expanded-message-input").performTextReplacement("Keep this unsent draft")
        closeEditorKeyboard()
        onView(isRoot()).inRoot(isDialog()).perform(ViewActions.pressBack())
        compose.onNodeWithTag("expanded-message-editor").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals("Keep this unsent draft", text)
            assertTrue(sent.isEmpty())
        }
    }

    @Test fun shortDraftStaysCompactAndWrappedDraftCanExpand() {
        var text by mutableStateOf("Short")
        compose.setContent {
            GaiaTheme {
                GaiaMessageInput(MessageInputState(text, false, true), MessageInputActions({ text = it }, {}, {}, {}))
            }
        }
        compose.onNodeWithContentDescription("Expand message").assertDoesNotExist()
        compose.runOnIdle { text = "First line\nSecond line" }
        compose.onNodeWithContentDescription("Expand message").assertDoesNotExist()
        compose.runOnIdle { text = "A long paragraph without explicit line breaks. ".repeat(20) }
        compose.onNodeWithContentDescription("Expand message").assertIsDisplayed().performClick()
        compose.onNodeWithTag("expanded-message-input").assertIsDisplayed()
    }

    private fun expandedSend() =
        compose.onNode(
            hasContentDescription("Send message") and hasAnyAncestor(hasTestTag("expanded-message-editor")),
        )

    private fun assertExpandedSelection(selection: TextRange) {
        compose.onNodeWithTag("expanded-message-input").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, selection),
        )
    }

    private fun closeEditorKeyboard() {
        // Apply pending Compose edits before Espresso sends a platform input-method command.
        compose.waitForIdle()
        onView(isRoot()).inRoot(isDialog()).perform(ViewActions.closeSoftKeyboard())
    }

    private fun dockedKeyboardVisible(): Boolean =
        try {
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            val keyboard = device.findObject(By.text("GAIA test keyboard"))

            keyboard != null && !keyboard.visibleBounds.isEmpty
        } catch (_: StaleObjectException) {
            false
        }

    @Test fun switchingConversationClosesThePreviousEditor() {
        var owner by mutableStateOf("first")
        var text by mutableStateOf("First draft\nSecond line\nThird line")
        compose.setContent {
            GaiaTheme {
                key(owner) {
                    GaiaMessageInput(MessageInputState(text, false, true), MessageInputActions({ text = it }, {}, {}, {}))
                }
            }
        }
        compose.onNodeWithContentDescription("Expand message").performClick()
        compose.runOnIdle {
            owner = "second"
            text = "Different conversation"
        }
        compose.onNodeWithTag("expanded-message-editor").assertDoesNotExist()
        compose.onNodeWithText("Different conversation").assertIsDisplayed()
    }
}
