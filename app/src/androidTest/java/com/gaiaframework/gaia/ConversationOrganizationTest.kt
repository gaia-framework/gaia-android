package com.gaiaframework.gaia

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso.closeSoftKeyboard
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.feature.chats.ChatsAction
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationListPane
import com.gaiaframework.gaia.feature.chats.ConversationRenameState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ConversationOrganizationTest {
    @get:Rule val compose = createComposeRule()
    private val first = ConversationSummary("first", "Alpha conversation", "model", null, null, false, null, null, null, null)
    private val second = first.copy(id = "second", title = "Beta conversation")

    @Test fun lightSearchSurvivesRestorationAndClearsWithoutOpeningAConversation() = search(false, 1f)

    @Test fun darkLargeSearchSurvivesRestorationAndClearsWithoutOpeningAConversation() = search(true, 2f)

    @Test fun lightRenameKeepsTheDraftOnFailureAndDisablesPendingControls() = rename(false, 1f)

    @Test fun darkLargeRenameKeepsTheDraftOnFailureAndDisablesPendingControls() = rename(true, 2f)

    private fun search(
        dark: Boolean,
        scale: Float,
    ) {
        val actions = mutableListOf<ChatsAction>()
        val restore = StateRestorationTester(compose)
        restore.setContent {
            ParityTestSurface(dark, scale) {
                ConversationListPane(ChatsUiState(conversations = listOf(first, second), isLoading = false), actions::add)
            }
        }
        compose.onNodeWithText("Search conversations").performTextReplacement("beta")
        closeSoftKeyboard()
        compose.onNodeWithText(first.title).assertDoesNotExist()
        compose.onNodeWithText(second.title).assertIsDisplayed()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(first.title).assertDoesNotExist()
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText(first.title).assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<ChatsAction>(), actions) }
    }

    private fun rename(
        dark: Boolean,
        scale: Float,
    ) {
        var state by mutableStateOf(ChatsUiState(conversations = listOf(first), isLoading = false))
        val actions = mutableListOf<ChatsAction>()
        compose.setContent {
            ParityTestSurface(dark, scale) {
                ConversationListPane(state) { action ->
                    actions += action
                    state =
                        when (action) {
                            is ChatsAction.RequestRename ->
                                state.copy(
                                    rename = ConversationRenameState(action.conversation.id, action.conversation.title),
                                )
                            is ChatsAction.RenameTitleChanged -> state.copy(rename = state.rename?.copy(title = action.value))
                            ChatsAction.ConfirmRename -> state.copy(rename = state.rename?.copy(busy = true))
                            ChatsAction.DismissRename -> state.copy(rename = null)
                            else -> state
                        }
                }
            }
        }
        compose.onNodeWithContentDescription("Conversation options").performClick()
        compose.onNodeWithText("Rename conversation").performClick()
        compose.onNodeWithText("Title").performTextReplacement("")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Title").performTextReplacement("Updated title")
        closeSoftKeyboard()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Cancel").assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(rename = state.rename?.copy(busy = false, error = "Rename failed. Try again.")) }
        compose.onNodeWithText("Updated title").assertIsDisplayed()
        compose.onNodeWithText("Rename failed. Try again.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText(first.title).assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, actions.count { it == ChatsAction.ConfirmRename }) }
    }
}
