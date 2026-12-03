package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.ReasoningDetails
import org.junit.Rule
import org.junit.Test

class ReasoningPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightReasoningStartsCollapsedAndKeepsTheAnswerVisible() = disclosure(false, 1f)

    @Test fun darkLargeReasoningExpandsAndCollapses() = disclosure(true, 2f)

    private fun disclosure(
        dark: Boolean,
        scale: Float,
    ) {
        compose.setContent {
            GaiaTheme(darkTheme = dark) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                        ReasoningDetails("**Planning the answer**\n\nKeep the response concise.")
                        Text("The answer is 42.")
                    }
                }
            }
        }
        compose.onNodeWithText("Planning the answer").assertDoesNotExist()
        compose.onNodeWithText("The answer is 42.").assertIsDisplayed()
        compose.onNodeWithText("Reasoning").performClick()
        awaitText("Planning the answer")
        compose.onNodeWithText("Keep the response concise.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("**Planning the answer**").assertDoesNotExist()
        compose.onNodeWithText("Reasoning").performScrollTo().performClick()
        compose.onNodeWithText("Planning the answer").assertDoesNotExist()
        compose.onNodeWithText("The answer is 42.").assertIsDisplayed()
    }

    @Test fun streamingUpdatesKeepTheChosenExpansionState() {
        var reasoning by mutableStateOf("Initial thought.")
        compose.setContent { GaiaTheme { ReasoningDetails(reasoning) } }
        compose.runOnIdle { reasoning = "New thought." }
        compose.onNodeWithText("New thought.").assertDoesNotExist()
        compose.onNodeWithText("Reasoning").performClick()
        awaitText("New thought.")
        compose.runOnIdle { reasoning = "**Complete summary.**" }
        awaitText("Complete summary.")
        compose.onNodeWithText("New thought.").assertDoesNotExist()
        compose.onNodeWithText("Reasoning").performClick()
        compose.runOnIdle { reasoning = "A later update." }
        compose.onNodeWithText("A later update.").assertDoesNotExist()
    }

    @Test fun reasoningBlocksExpandIndependently() {
        compose.setContent {
            GaiaTheme {
                Column {
                    ReasoningDetails("First summary.")
                    ReasoningDetails("Second summary.")
                }
            }
        }
        compose.onAllNodesWithText("Reasoning")[0].performClick()
        awaitText("First summary.")
        compose.onNodeWithText("Second summary.").assertDoesNotExist()
        compose.onAllNodesWithText("Reasoning")[1].performClick()
        awaitText("Second summary.")
        compose.onAllNodesWithText("Reasoning")[0].performClick()
        compose.onNodeWithText("First summary.").assertDoesNotExist()
        compose.onNodeWithText("Second summary.").assertIsDisplayed()
    }

    @Test fun expansionSurvivesUiStateRestoration() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { GaiaTheme { ReasoningDetails("Retained summary.") } }
        compose.onNodeWithText("Reasoning").performClick()
        awaitText("Retained summary.")
        restoration.emulateSavedInstanceStateRestore()
        awaitText("Retained summary.")
        compose.onNodeWithText("Reasoning").performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Retained summary.").assertDoesNotExist()
    }

    @Test fun emptyReasoningDoesNotLeaveAnExpander() {
        compose.setContent { GaiaTheme { ReasoningDetails(" \n ") } }
        compose.onNodeWithText("Reasoning").assertDoesNotExist()
    }

    private fun awaitText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}
