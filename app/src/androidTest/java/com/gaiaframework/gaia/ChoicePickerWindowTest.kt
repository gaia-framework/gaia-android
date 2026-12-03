package com.gaiaframework.gaia

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

class ChoicePickerWindowTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(DockedKeyboardRule()).around(compose)

    @Test fun landscapeSearchRemainsVisibleWhenTheKeyboardResizesThePicker() {
        var selected = "one"
        compose.setContent {
            GaiaTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    GaiaChoicePicker("Model", selected, listOf(GaiaChoice("one", "Model one"), GaiaChoice("two", "Model two"))) {
                        selected = it
                    }
                }
            }
        }
        compose.onNodeWithTag("choice-picker-Model").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("choice-dialog-Model")).fetchSemanticsNodes().size == 1
        }
        val dialog = compose.onNodeWithTag("choice-dialog-Model").assertIsDisplayed()
        closePickerKeyboard()
        val fullHeight = dialog.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        val search = compose.onNodeWithText("Search Model")
        search.performClick()
        compose.waitUntil(5_000) { dockedKeyboardVisible() }
        compose.waitUntil(5_000) { dialog.getUnclippedBoundsInRoot().let { it.bottom - it.top } < fullHeight }
        search
            .assertIsDisplayed()
            .assertIsFocused()
            .performTextInput("two")
        search.assertTextContains("two")
        captureVisual("landscape-keyboard")
        val fieldBounds = search.getUnclippedBoundsInRoot()
        val dialogBounds = dialog.getUnclippedBoundsInRoot()
        assertTrue(
            "Search must fit above the keyboard",
            fieldBounds.top >= dialogBounds.top && fieldBounds.bottom <= dialogBounds.bottom,
        )
        closePickerKeyboard()
        compose.waitUntil(5_000) { dialog.getUnclippedBoundsInRoot().let { it.bottom - it.top } >= fullHeight }
        compose.onNodeWithTag("choice-two").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("two", selected) }
    }

    private fun closePickerKeyboard() {
        compose.closeDialogKeyboardAndAwaitLayout()
        compose.waitUntil(5_000) { !dockedKeyboardVisible() }
    }

    private fun dockedKeyboardVisible(): Boolean =
        try {
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            val keyboard = device.findObject(By.text("GAIA test keyboard"))
            keyboard != null && !keyboard.visibleBounds.isEmpty
        } catch (_: StaleObjectException) {
            false
        }
}
