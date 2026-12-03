package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.feature.home.HomeContent
import com.gaiaframework.gaia.feature.home.HomeUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class HomePresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightHomeOffersFullWidthRecentRowsAndSeeAll() = recentRows(dark = false, fontScale = 1f, width = 320)

    @Test fun darkLargeTextHomeKeepsEveryRecentRowReachable() = recentRows(dark = true, fontScale = 2f, width = 320)

    @Test fun homeKeepsRecentRowsAcrossBothShortcutColumns() = recentRows(dark = true, fontScale = 1f, width = 360)

    @Test fun emptyHomeOmitsTheRecentSection() {
        compose.setContent { GaiaTheme { HomeContent(HomeUiState(loading = false), {}) } }
        compose.onNodeWithText("Recent conversations").assertDoesNotExist()
        compose.onNodeWithText("See all").assertDoesNotExist()
    }

    private fun recentRows(
        dark: Boolean,
        fontScale: Float,
        width: Int,
    ) {
        val conversations = (1..3).map(::conversation)
        val routes = mutableListOf<String>()
        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Box(Modifier.size(width.dp, 560.dp)) {
                        HomeContent(HomeUiState(recent = conversations, loading = false), routes::add)
                    }
                }
            }
        }

        conversations.forEach { conversation ->
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(conversation.title))
            compose
                .onNodeWithText(conversation.title)
                .assertIsDisplayed()
                .assertWidthIsAtLeast((width - 90).dp)
                .assertHeightIsAtLeast(48.dp)
                .assert(
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, if (conversation.hasUnread) "Unread" else "Read"),
                ).performClick()
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("See all"))
        compose.onNodeWithText("See all").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(conversations.map { "chat/${it.id}" } + "chats", routes)
        }
    }

    private fun conversation(index: Int) =
        ConversationSummary(
            id = "recent-$index",
            title = "Recent $index: a longer conversation title that wraps on a narrow phone",
            model = "model",
            createdAt = null,
            lastActivityAt = Instant.now().minusSeconds(index * 3600L).toString(),
            hasUnread = index == 2,
            latestMessageSequence = null,
            lastReadMessageSequence = null,
            instructions = null,
            assistantId = null,
        )
}
