package com.gaiaframework.gaia

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.feature.chats.ChatsAction
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationListPane
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ConversationRefreshPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun refreshAndRetryKeepTheExistingConversationVisible() {
        val item = ConversationSummary("one", "Retained conversation", "model", null, null, false, null, null, null, null)
        var state by mutableStateOf(ChatsUiState(conversations = listOf(item), isLoading = false, conversationListError = "Refresh failed"))
        val actions = mutableListOf<ChatsAction>()
        compose.setContent { GaiaTheme { ConversationListPane(state, actions::add) } }
        compose.onNodeWithText("Retained conversation").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(ChatsAction.RefreshConversations, actions.last())
        compose.runOnIdle { state = state.copy(conversationListError = null) }
        compose.onRoot().performTouchInput { swipeDown(startY = centerY * 0.5f, endY = bottom - 1) }
        assertEquals(2, actions.count { it == ChatsAction.RefreshConversations })
        compose.runOnIdle { state = state.copy(isLoading = true) }
        compose.onNodeWithText("Retained conversation").assertIsDisplayed()
    }
}
