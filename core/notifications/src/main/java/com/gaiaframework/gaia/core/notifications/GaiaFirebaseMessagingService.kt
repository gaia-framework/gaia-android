package com.gaiaframework.gaia.core.notifications

import android.net.Uri
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class GaiaFirebaseMessagingService : FirebaseMessagingService() {
    @Inject lateinit var configuration: com.gaiaframework.gaia.core.model.EnvironmentConfiguration

    @Inject lateinit var registration: PushRegistrationCoordinator

    @Inject lateinit var activeConversation: ActiveConversationTracker

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        if (FirebaseApp.getApps(this).isEmpty()) return
        scope.launch { runCatching { registration.onNewToken(token) } }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (FirebaseApp.getApps(this).isEmpty()) return
        message.notificationEnvelope()?.let { notification ->
            postGaiaNotification(notification.id, notification.title, notification.body, notification.deepLink)
        }
    }

    private fun RemoteMessage.notificationEnvelope(): NotificationEnvelope? {
        val payload = FcmPayloadParser.parse(data, messageId, notification?.title, notification?.body) ?: return null
        val conversationId = payload.conversationId ?: NotificationDeepLink.conversationId(payload.url)
        if (conversationId != null && activeConversation.isVisible(conversationId)) return null
        return NotificationEnvelope(
            id = payload.id,
            title = payload.title,
            body = payload.preview,
            deepLink = NotificationDeepLink.resolve(payload.url, payload.id, configuration.webBaseUrl),
        )
    }

    private data class NotificationEnvelope(
        val id: String,
        val title: String,
        val body: String,
        val deepLink: Uri,
    )
}
