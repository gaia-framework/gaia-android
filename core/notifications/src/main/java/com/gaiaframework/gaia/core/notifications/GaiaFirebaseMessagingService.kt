package com.gaiaframework.gaia.core.notifications

import android.net.Uri
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

@AndroidEntryPoint
class GaiaFirebaseMessagingService : FirebaseMessagingService() {
    @Inject lateinit var configuration: com.gaiaframework.gaia.core.model.EnvironmentConfiguration

    @Inject lateinit var registration: PushRegistrationCoordinator

    @Inject lateinit var activeConversation: ActiveConversationTracker

    @Inject lateinit var sessions: SessionManager

    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var insightPush: InsightPushDelivery

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        if (FirebaseApp.getApps(this).isEmpty()) return
        scope.launch { runCatching { registration.onNewToken(token) } }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (FirebaseApp.getApps(this).isEmpty()) return
        if (message.data["type"] == "insight.available" || message.data["category"] == "insights") {
            receiveInsight(message)
            return
        }
        message.notificationEnvelope()?.let { notification ->
            postGaiaNotification(notification.id, notification.title, notification.body, notification.deepLink)
        }
    }

    private fun receiveInsight(message: RemoteMessage) {
        // Firebase invokes this callback on its worker thread. Bound the read before returning the service.
        runCatching {
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(INSIGHT_TIMEOUT_MS) {
                    if (activeConversation.isAppForeground) return@withTimeoutOrNull
                    if (sessions.state.value == AuthSessionState.Restoring) sessions.restore()
                    val auth = sessions.state.value as? AuthSessionState.SignedIn ?: return@withTimeoutOrNull
                    insightPush.deliver(this@GaiaFirebaseMessagingService, message, auth) {
                        val current = sessions.state.value as? AuthSessionState.SignedIn
                        current?.sessionGeneration == auth.sessionGeneration &&
                            !activeConversation.isAppForeground &&
                            settings.settings.first().pushNotificationsEnabled
                    }
                }
            }
        }
    }

    private fun RemoteMessage.notificationEnvelope(): NotificationEnvelope? {
        val payload = FcmPayloadParser.parse(data, messageId, notification?.title, notification?.body) ?: return null
        val link = NotificationDeepLink.resolve(payload.url, payload.id, configuration.webBaseUrl)
        if (NotificationDeepLink.isInsightLink(link)) return null
        val activity = isActivityLink(link)
        val conversationId = payload.conversationId ?: NotificationDeepLink.conversationId(payload.url)
        if (conversationId != null && activeConversation.isVisible(conversationId)) return null
        return NotificationEnvelope(
            id = payload.id,
            title = if (activity) "GAIA" else payload.title,
            body = if (activity) "Review your activity" else payload.preview,
            deepLink = link,
        )
    }

    private data class NotificationEnvelope(
        val id: String,
        val title: String,
        val body: String,
        val deepLink: Uri,
    )

    private companion object {
        const val INSIGHT_TIMEOUT_MS = 5_000L
    }
}
