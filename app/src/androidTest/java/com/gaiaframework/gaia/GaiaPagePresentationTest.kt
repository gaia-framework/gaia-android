package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.feature.home.HomeContent
import com.gaiaframework.gaia.feature.home.HomeUiState
import com.gaiaframework.gaia.feature.shell.MoreHubScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GaiaPagePresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun homeActionsRemainReachableOnANarrowScreenWithLargeText() {
        val routes = mutableListOf<String>()
        var refreshes = 0
        compose.setContent {
            GaiaTheme(darkTheme = true, dynamicColor = false) {
                DestinationTheme(GaiaRoute.Home) {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                        Box(Modifier.widthIn(max = 340.dp)) {
                            HomeContent(
                                state = HomeUiState(connected = true, loading = false),
                                onShortcut = routes::add,
                                onRefresh = { refreshes++ },
                            )
                        }
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Refresh home").performClick()
        val shortcuts =
            mapOf(
                "New chat" to "chat/new",
                "Camera chat" to "chat/camera",
                "Voice" to "voice/call",
                "Translation" to "voice/translate",
                "Create" to "create",
                "Tasks" to "tasks",
                "Notifications" to "notifications",
                "System status" to "status",
            )
        shortcuts.keys.forEach { label ->
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
            compose.onNodeWithText(label).assertIsDisplayed().performClick()
        }
        compose.runOnIdle {
            assertEquals(1, refreshes)
            assertEquals(shortcuts.values.toList(), routes)
        }
    }

    @Test fun moreStillRequiresExplicitSignOutConfirmation() {
        var signOuts = 0
        compose.setContent {
            GaiaTheme(darkTheme = false, dynamicColor = false) {
                DestinationTheme(GaiaRoute.More) {
                    MoreHubScreen(onAction = {}, onSignOut = { signOuts++ })
                }
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Sign out"))
        compose.onNodeWithText("Sign out").performClick()
        compose.onNodeWithText("Sign out of GAIA?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, signOuts) }
    }
}
