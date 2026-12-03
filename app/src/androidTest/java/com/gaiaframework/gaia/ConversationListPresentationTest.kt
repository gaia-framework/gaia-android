package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.feature.chats.ChatsAction
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationListPane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ConversationListPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun lightListOffersDeletionInAnAccessibleMenu() = listMenu(dark = false, fontScale = 1f, longPress = false)

    @Test
    fun darkLargeTextListSupportsLongPressWithoutOpeningTheChat() = listMenu(dark = true, fontScale = 2f, longPress = true)

    private fun listMenu(
        dark: Boolean,
        fontScale: Float,
        longPress: Boolean,
    ) {
        val conversation =
            ConversationSummary(
                id = "chat",
                title = "A conversation with a long title that wraps on a narrow phone",
                model = "provider/a-long-model-name",
                createdAt = null,
                lastActivityAt = null,
                hasUnread = true,
                latestMessageSequence = 2,
                lastReadMessageSequence = 1,
                instructions = null,
                assistantId = null,
            )
        val actions = mutableListOf<ChatsAction>()
        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Box(Modifier.width(320.dp)) {
                        ConversationListPane(ChatsUiState(conversations = listOf(conversation), isLoading = false), actions::add)
                    }
                }
            }
        }

        compose.onNodeWithText("Unread").assertDoesNotExist()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Unread")).assertIsDisplayed()
        compose.onNodeWithText("Delete").assertDoesNotExist()
        val options = compose.onNodeWithContentDescription("Conversation options")
        options.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

        if (longPress) {
            compose.onNodeWithText(conversation.title).performTouchInput { longClick() }
        } else {
            options.performClick()
        }

        compose.runOnIdle { assertTrue(actions.isEmpty()) }
        compose.onNodeWithText("Delete conversation").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(ChatsAction.RequestDelete(conversation)), actions) }
        compose.onNodeWithText("Delete conversation").assertDoesNotExist()
        compose.onNodeWithText(conversation.title).performClick()
        compose.runOnIdle { assertEquals(ChatsAction.SelectConversation("chat"), actions.last()) }
    }
}
