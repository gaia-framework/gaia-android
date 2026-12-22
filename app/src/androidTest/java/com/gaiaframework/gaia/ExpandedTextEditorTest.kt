package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ExpandedTextEditorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightEditorKeepsTheFormDraftSelectionAndRestoresTheOpenEditor() = edit(false, 1f)

    @Test fun darkLargeEditorKeepsTheFormDraftSelectionAndRestoresTheOpenEditor() = edit(true, 2f)

    private fun edit(
        dark: Boolean,
        scale: Float,
    ) {
        var value by mutableStateOf("First paragraph.\n\nSecond paragraph.")
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    GaiaExpandableTextField(value, { value = it }, "Instructions")
                }
            }
        }
        compose.onNodeWithText("Instructions").performTextInputSelection(TextRange(0, 5))
        closeSoftKeyboard()
        compose.onNodeWithContentDescription("Expand Instructions").performClick()
        input().assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, 5)))
        input().performTextInput("Edited")
        // Settle the IME edit before selecting the text to be saved across recreation.
        closeEditorKeyboard()
        input().assertTextEquals("Edited paragraph.\n\nSecond paragraph.")
        input().performTextInputSelection(TextRange(7, 16))
        input().assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(7, 16)))
        restoration.emulateSavedInstanceStateRestore()
        input().assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(7, 16)))
        closeEditorKeyboard()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithTag("expanded-text-editor").assertDoesNotExist()
        compose
            .onNodeWithText(
                "Instructions",
            ).assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(7, 16)))
        compose.runOnIdle { assertEquals("Edited paragraph.\n\nSecond paragraph.", value) }
    }

    @Test fun emptyInstructionsCanExpandAndBackKeepsEditsIncludingClearing() {
        var value by mutableStateOf("")
        compose.setContent { GaiaTheme { GaiaExpandableTextField(value, { value = it }, "Instructions") } }
        compose.onNodeWithContentDescription("Expand Instructions").performClick()
        input().performTextInput("A longer instruction.\nNext line.")
        closeEditorKeyboard()
        onView(isRoot()).inRoot(isDialog()).perform(ViewActions.pressBack())
        compose.runOnIdle { assertEquals("A longer instruction.\nNext line.", value) }
        compose.onNodeWithContentDescription("Expand Instructions").performClick()
        input().performTextReplacement("")
        closeEditorKeyboard()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle { assertEquals("", value) }
    }

    @Test fun disabledFieldsCannotExpandAndAnOpenEditorStopsEditingWhileBusy() {
        var enabled by mutableStateOf(false)
        var value by mutableStateOf("Keep this")
        compose.setContent { GaiaTheme { GaiaExpandableTextField(value, { value = it }, "Instructions", enabled = enabled) } }
        compose.onNodeWithContentDescription("Expand Instructions").assertIsNotEnabled()
        compose.runOnIdle { enabled = true }
        compose.onNodeWithContentDescription("Expand Instructions").performClick()
        compose.runOnIdle { enabled = false }
        val edit =
            input()
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsActions.SetText)
                ?.action
        compose.runOnIdle { assertFalse(edit?.invoke(AnnotatedString("Blocked edit")) ?: false) }
        closeEditorKeyboard()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle { assertEquals("Keep this", value) }
    }

    @Test fun longInlineTextIsBoundedAndEditingOneFieldDoesNotChangeAnother() {
        var instructions by mutableStateOf("Long instructions.\n".repeat(100))
        var description by mutableStateOf("Separate description")
        compose.setContent {
            GaiaTheme {
                Column(Modifier.width(320.dp)) {
                    GaiaExpandableTextField(instructions, { instructions = it }, "Instructions")
                    GaiaExpandableTextField(description, { description = it }, "Description")
                }
            }
        }
        val bounds = compose.onNodeWithText("Instructions").getUnclippedBoundsInRoot()
        assertTrue(bounds.bottom - bounds.top <= 240.dp)
        compose.onNodeWithContentDescription("Expand Description").performClick()
        input().performTextReplacement("Edited description")
        closeEditorKeyboard()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle {
            assertEquals("Long instructions.\n".repeat(100), instructions)
            assertEquals("Edited description", description)
        }
    }

    @Test fun restoredEditorUsesTheCurrentHostValueInsteadOfSavingASecondTextCopy() {
        var value by mutableStateOf("Old form draft")
        val restoration = StateRestorationTester(compose)
        restoration.setContent { GaiaTheme { GaiaExpandableTextField(value, { value = it }, "Instructions") } }
        compose.onNodeWithContentDescription("Expand Instructions").performClick()
        compose.runOnIdle { value = "Current host draft" }
        restoration.emulateSavedInstanceStateRestore()
        input().assertTextEquals("Current host draft")
    }

    @Test fun changingTheFormOwnerClosesItsEditor() {
        var owner by mutableStateOf("first")
        compose.setContent { GaiaTheme { key(owner) { GaiaExpandableTextField(owner, {}, "Instructions") } } }
        compose.onNodeWithContentDescription("Expand Instructions").performClick()
        compose.runOnIdle { owner = "second" }
        compose.onNodeWithTag("expanded-text-editor").assertDoesNotExist()
        compose.onNodeWithText("second").assertIsDisplayed()
    }

    private fun closeEditorKeyboard() {
        onView(isRoot()).inRoot(isDialog()).perform(ViewActions.closeSoftKeyboard())
    }

    private fun input() = compose.onNodeWithTag("expanded-text-input")
}
