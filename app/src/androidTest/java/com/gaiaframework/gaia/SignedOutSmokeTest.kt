package com.gaiaframework.gaia

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gaiaframework.gaia.core.notifications.NotificationDeepLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SignedOutSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun signedOutAppShowsHostedGaiaSignIn() {
        compose.onNodeWithText("GAIA").assertIsDisplayed()
        val action = "Connect to a server"
        compose.onNodeWithText(action).assertIsDisplayed()
        compose
            .onNodeWithText("Your assistants, conversations, voice, and connected world—securely available on Android.")
            .assertIsDisplayed()
    }

    @Test
    fun voiceShortcutRetainsItsOneShotAction() {
        assertEquals("voice/call", deepLinkRoute(Uri.parse("gaia://voice/call")))
    }

    @Test
    fun trustedConversationLinkRetainsRecoveryTargets() {
        val route =
            deepLinkRoute(
                Uri.parse("https://chat.gaiaframework.com/conversations/conversation-1?runId=run-2&approvalRequestId=approval-3"),
            )

        assertEquals("chat/conversation-1?runId=run-2&approvalRequestId=approval-3", route)
    }

    @Test
    fun onlyCanonicalWorkflowLinksOpenExecutions() {
        val origin = "https://chat.gaiaframework.com"
        val canonical = Uri.parse("$origin/workflow-executions/run-7")

        assertEquals(GaiaRoute.Workflows("run-7", requestGeneration = 3), DeepLinkRequest(3, canonical, webOrigin = origin).toRoute())
        for (url in listOf("https://other.example/workflow-executions%2Frun-7", "gaia://workflow-executions%2Frun-7")) {
            assertEquals(GaiaRoute.Notifications, DeepLinkRequest(3, Uri.parse(url), webOrigin = origin).toRoute())
        }
    }

    @Test
    fun notificationLinkRetainsTrustedRecoveryTargets() {
        val result =
            NotificationDeepLink.resolve(
                "https://chat.gaiaframework.com/conversations/conversation-1?runId=run-2&approvalRequestId=approval-3",
                "notification-4",
            )

        assertEquals("gaia", result.scheme)
        assertEquals("chat", result.host)
        assertEquals("conversation-1", result.pathSegments.single())
        assertEquals("run-2", result.getQueryParameter("runId"))
        assertEquals("approval-3", result.getQueryParameter("approvalRequestId"))
        assertEquals("notification-4", result.getQueryParameter("notificationId"))
    }

    @Test
    fun watcherNotificationOpensTheWatcherWithItsReadReceipt() {
        val link = NotificationDeepLink.resolve("/watchers?watcher=watch-42", "notice-4")
        assertNull(NotificationDeepLink.conversationId("/watchers?watcher=watch-42"))
        assertEquals("notice-4", link.getQueryParameter("notificationId"))
        assertEquals(GaiaRoute.Watchers("watch-42"), nativeGaiaRoute(deepLinkRoute(link)))
        assertEquals("notifications", NotificationDeepLink.resolve("https://example.org/watchers?watcher=x", "notice").host)
    }

    @Test
    fun untrustedNotificationUrlCannotBecomeNavigationTarget() {
        val result = NotificationDeepLink.resolve("https://attacker.example/conversations/private", "notification-1")

        assertEquals("notifications", result.host)
        assertNull(NotificationDeepLink.conversationId("https://attacker.example/conversations/private"))
    }
}
