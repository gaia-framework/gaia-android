package com.gaiaframework.gaia

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChoicePickerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun unselectedReferencePickerShowsAvailableChoices() {
        var selected = ""
        compose.setContent { GaiaChoicePicker("Saved media", "", listOf(GaiaChoice("image", "Reference.png"))) { selected = it } }
        compose.onNodeWithText("Select an option").assertIsDisplayed().performClick()
        compose.onNodeWithText("Reference.png").performClick()
        assertEquals("image", selected)
    }

    @Test fun currentSelectionScrollAndSearchSurviveRestoration() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            GaiaTheme {
                GaiaChoicePicker("Model", "model-70", (0..100).map { GaiaChoice("model-$it", "Model $it") }) {}
            }
        }
        compose.onNodeWithTag("choice-picker-Model").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("choice-dialog-Model")).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag("choice-model-70").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithTag("choice-list-Model").performScrollToNode(hasTestTag("choice-model-90"))
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("choice-model-90").assertIsDisplayed()
        compose.onNodeWithText("Search Model").performTextReplacement("model-25")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Search Model").assertTextContains("model-25")
        compose.onNodeWithTag("choice-model-25").assertIsDisplayed()
    }

    @Test fun lightCatalogSearchSelectionAndDismissal() = catalog(false)

    @Test fun darkCatalogSearchSelectionAndDismissal() = catalog(true)

    @Test fun emptyCatalogPreservesUnknownSelection() {
        compose.setContent {
            GaiaTheme { GaiaChoicePicker("Model", "custom/existing-model", emptyList()) { error("Must not select") } }
        }
        compose.onNodeWithText("custom/existing-model").assertIsDisplayed()
        compose.onNodeWithTag("choice-picker-Model").assertIsNotEnabled()
    }

    @Test fun disabledPickerCannotChangeSelection() {
        compose.setContent {
            GaiaTheme {
                GaiaChoicePicker("Model", "one", listOf(GaiaChoice("one", "Model one")), enabled = false) { error("Must not select") }
            }
        }
        compose.onNodeWithTag("choice-picker-Model").assertIsNotEnabled()
    }

    private fun catalog(dark: Boolean) {
        val selections = mutableListOf<String>()
        val choices =
            (0..59).map { GaiaChoice("provider/model-$it", "Model $it", "provider/model-$it") } +
                listOf(GaiaChoice("other/model-59", "Model 59", "other/model-59"))
        compose.setContent {
            var selected by remember { mutableStateOf("provider/model-0") }
            GaiaTheme(darkTheme = dark) {
                GaiaChoicePicker("Model", selected, choices) {
                    selected = it
                    selections += it
                }
            }
        }
        compose.onNodeWithTag("choice-picker-Model").performClick()
        compose.onNodeWithTag("choice-provider/model-0").assertIsSelected()
        compose.onNodeWithTag("choice-list-Model").performScrollToNode(hasTestTag("choice-other/model-59"))
        compose.onNodeWithTag("choice-other/model-59").assertIsDisplayed()
        compose.onNodeWithText("Search Model").performTextReplacement("nonexistent")
        compose.onNodeWithText("No matching options").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText("Search Model").performTextReplacement("OTHER/MODEL-59")
        compose.onNodeWithTag("choice-other/model-59").performClick()
        compose.onNodeWithTag("choice-dialog-Model").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("other/model-59"), selections) }
        compose.onNodeWithTag("choice-picker-Model").performClick()
        compose.onNodeWithText("Search Model").performTextReplacement("other/model-59")
        compose.onNodeWithTag("choice-other/model-59").assertIsSelected()
        compose.onNodeWithContentDescription("Close Model picker").performClick()
        compose.runOnIdle { assertEquals(listOf("other/model-59"), selections) }
    }
}
