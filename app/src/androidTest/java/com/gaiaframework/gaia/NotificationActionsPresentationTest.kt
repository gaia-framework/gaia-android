package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.model.NotificationPreferences
import com.gaiaframework.gaia.feature.notifications.NotificationFeedback
import com.gaiaframework.gaia.feature.notifications.NotificationResult
import com.gaiaframework.gaia.feature.notifications.NotificationRow
import com.gaiaframework.gaia.feature.notifications.NotificationRowState
import com.gaiaframework.gaia.feature.notifications.NotificationsAction
import com.gaiaframework.gaia.feature.notifications.NotificationsContent
import com.gaiaframework.gaia.feature.notifications.NotificationsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NotificationActionsPresentationTest {
    @get:Rule val compose = createComposeRule()
    private val item = NotificationItem("one", "Build complete", "Ready to review", null, false, false, "normal", null, null)

    @Test fun readMenuIsExplicitAndLongPressEntersSelectionWithoutOpening() {
        var selecting by mutableStateOf(false)
        var opened = 0
        var read = 0
        compose.setContent {
            GaiaTheme {
                Column(Modifier.width(320.dp)) {
                    NotificationRow(item, NotificationRowState(selecting = selecting), { selecting = true }, { opened++ }, { read++ })
                }
            }
        }
        compose.onNodeWithContentDescription("Select Build complete").assertDoesNotExist()
        compose.onNodeWithContentDescription("Notification options").performClick()
        compose.onNodeWithText("Mark read").performClick()
        assertEquals(1, read)
        compose.onNodeWithText("Build complete").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Select Build complete").assertIsDisplayed()
        compose.onNodeWithContentDescription("Notification options").assertDoesNotExist()
        assertEquals(0, opened)
    }

    @Test fun readNotificationOffersMarkUnread() {
        var calls = 0
        compose.setContent {
            GaiaTheme(darkTheme = true) { NotificationRow(item.copy(read = true), NotificationRowState(), {}, {}, { calls++ }) }
        }
        compose.onNodeWithContentDescription("Notification options").performClick()
        compose.onNodeWithText("Mark unread").performClick()
        assertEquals(1, calls)
    }

    @Test fun busyActionsAreDisabledAndCompletionHasSnackbarFeedback() {
        var state by mutableStateOf(NotificationsUiState(items = listOf(item), loading = false, busy = true))
        val actions = mutableListOf<NotificationsAction>()
        compose.setContent { GaiaTheme { NotificationsContent(state, actions::add, {}) } }
        compose.onNodeWithText("Mark all read").assertIsNotEnabled()
        compose.onNodeWithText("Preferences").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Notification options").assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(busy = false, feedback = NotificationFeedback(1, NotificationResult.READ)) }
        compose.onNodeWithText("Marked read").assertIsDisplayed()
        assertTrue(actions.none { it == NotificationsAction.MarkAllRead })
    }

    @Test fun selectionActionsRequireItemsAndDeleteStillRequiresConfirmation() {
        var state by mutableStateOf(NotificationsUiState(items = listOf(item), loading = false, selecting = true))
        val actions = mutableListOf<NotificationsAction>()
        compose.setContent { GaiaTheme { NotificationsContent(state, actions::add, {}) } }
        compose.onNodeWithText("Delete").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Select Build complete").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(selectedIds = setOf(item.id)) }
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete selected notifications?").assertIsDisplayed()
        assertTrue(actions.none { it == NotificationsAction.DeleteSelected })
        compose.onNodeWithText("The selected notifications will be permanently removed.").assertIsDisplayed()
    }

    @Test fun retainedRowsStayVisibleWithRetryAndPullToRefresh() {
        var state by mutableStateOf(NotificationsUiState(items = listOf(item), loading = false, error = "Refresh failed"))
        val actions = mutableListOf<NotificationsAction>()
        compose.setContent {
            GaiaTheme(darkTheme = true) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    NotificationsContent(state, actions::add, {})
                }
            }
        }
        compose.onNodeWithText("Build complete").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(NotificationsAction.Refresh, actions.last())
        compose.runOnIdle { state = state.copy(error = null) }
        compose.onRoot().performTouchInput { swipeDown(startY = centerY * 0.5f, endY = bottom - 1) }
        assertEquals(2, actions.count { it == NotificationsAction.Refresh })
        compose.runOnIdle { state = state.copy(loading = true) }
        compose.onNodeWithText("Build complete").assertIsDisplayed()
    }

    @Test fun expandedLinksSelectInsteadOfNavigatingAndPendingRowsStayInert() {
        var state by mutableStateOf(NotificationRowState())
        val opened = mutableListOf<String>()
        var selected = 0
        val notice = item.copy(body = "[Guide](https://example.test/guide)\n\n" + "More details. ".repeat(40))
        compose.setContent {
            GaiaTheme {
                CompositionLocalProvider(
                    LocalUriHandler provides
                        object : UriHandler {
                            override fun openUri(uri: String) {
                                opened.add(uri)
                            }
                        },
                ) {
                    Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                        NotificationRow(notice, state, { selected++ }, {}, {})
                    }
                }
            }
        }
        compose.onNodeWithText("Show more").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Guide").fetchSemanticsNodes().isNotEmpty() }
        tapGuide()
        assertEquals(listOf("https://example.test/guide"), opened)
        compose.runOnIdle { state = state.copy(selecting = true) }
        tapGuide()
        assertEquals(1, selected)
        assertEquals(1, opened.size)
        compose.runOnIdle { state = state.copy(enabled = false) }
        tapGuide()
        assertEquals(1, selected)
        assertEquals(1, opened.size)
        compose.onNodeWithText("Show less").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(enabled = true) }
        compose.onNodeWithText("Show less").performClick()
        assertEquals(2, selected)
        compose.onNodeWithText("Show less").assertIsDisplayed()
    }

    @Test fun refreshDisablesPreferencesSaveUntilTheListIsReady() {
        var state by mutableStateOf(
            NotificationsUiState(loading = false, preferencesOpen = true, preferences = NotificationPreferences(emptyMap())),
        )
        val actions = mutableListOf<NotificationsAction>()
        compose.setContent { GaiaTheme { NotificationsContent(state, actions::add, {}) } }
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.runOnIdle { state = state.copy(loading = true) }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        assertTrue(actions.none { it == NotificationsAction.SavePreferences })
        compose.runOnIdle { state = state.copy(loading = false) }
        compose.onNodeWithText("Save").performClick()
        assertEquals(1, actions.count { it == NotificationsAction.SavePreferences })
    }

    @Test fun refreshKeepsDeleteConfirmationOpenWithItsActionDisabled() {
        var state by mutableStateOf(
            NotificationsUiState(items = listOf(item), loading = false, selecting = true, selectedIds = setOf(item.id)),
        )
        val actions = mutableListOf<NotificationsAction>()
        compose.setContent { GaiaTheme(darkTheme = true) { NotificationsContent(state, actions::add, {}) } }
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle { state = state.copy(loading = true) }
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).assertIsNotEnabled()
        compose.onNodeWithText("Delete selected notifications?").assertIsDisplayed()
        assertTrue(actions.none { it == NotificationsAction.DeleteSelected })
        compose.runOnIdle { state = state.copy(loading = false) }
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(1, actions.count { it == NotificationsAction.DeleteSelected })
    }

    private fun tapGuide() {
        compose.onNodeWithText("Guide").performScrollTo().performFirstLinkClick()
        compose.waitForIdle()
    }
}
