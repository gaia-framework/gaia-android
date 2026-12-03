package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.IntegrationAccount
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.feature.integrations.ConnectedAccountCard
import com.gaiaframework.gaia.feature.integrations.IntegrationsAction
import com.gaiaframework.gaia.feature.integrations.IntegrationsUiState
import com.gaiaframework.gaia.feature.notifications.NotificationRow
import com.gaiaframework.gaia.feature.notifications.NotificationRowState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AccountListPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun integrationDisconnectRequiresConfirmationAndActionsWrapAtLargeText() {
        val account = IntegrationAccount("fixture", "github", "Example account", true, false, emptyList())
        val actions = mutableListOf<IntegrationsAction>()
        compose.setContent {
            GaiaTheme(darkTheme = true) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                        ConnectedAccountCard(account, IntegrationsUiState(), actions::add)
                    }
                }
            }
        }
        compose.onNodeWithText("Make primary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Disconnect").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(actions.isEmpty())
        compose.onNodeWithText("Disconnect").performClick()
        compose.onNodeWithText("Disconnect account?").assertIsDisplayed()
        // Select the dialog's action rather than the underlying account card.
        compose
            .onNode(
                hasText("Disconnect") and
                    hasAnyAncestor(
                        isDialog(),
                    ),
            ).performClick()
        assertEquals(listOf(IntegrationsAction.Disconnect(account)), actions)
    }

    @Test fun longNotificationExpandsWithoutOpeningOrMarkingItRead() {
        var opened = 0
        var read = 0
        var selected = 0
        val body = "A longer notification with details worth keeping. ".repeat(30)
        val item = NotificationItem("notice", "Build complete", "Preview", body, false, false, "normal", null, null)
        compose.setContent {
            GaiaTheme {
                Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                    NotificationRow(item, NotificationRowState(), { selected++ }, { opened++ }, { read++ })
                }
            }
        }
        compose.onNodeWithText("Show more").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(body).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Show less").performScrollTo().performClick()
        assertEquals(0, opened)
        compose.onNodeWithContentDescription("Notification options").performScrollTo().performClick()
        compose.onNodeWithText("Mark read").performClick()
        compose.onNodeWithContentDescription("Notification options").performScrollTo().performClick()
        compose.onNodeWithText("Select").performClick()
        assertEquals(1, read)
        assertEquals(1, selected)
        assertEquals(0, opened)
    }
}
