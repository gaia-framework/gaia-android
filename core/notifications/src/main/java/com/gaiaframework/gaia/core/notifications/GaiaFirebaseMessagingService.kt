package com.gaiaframework.gaia.core.notifications

import android.net.Uri
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.notifications.CodeAlert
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

    @Inject lateinit var codePush: CodePushDelivery

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        if (FirebaseApp.getApps(this).isEmpty()) return
        scope.launch { runCatching { registration.onNewToken(token) } }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (FirebaseApp.getApps(this).isEmpty()) return
        val assignment = message.data["type"] == ACTIVITY_UPDATE || CodeAlert.accepts(message.data["type"])
        if (assignment || message.data["type"] == "insight.available" || message.data["category"] == "insights") {
            receivePrivateAlert(message, assignment)
            return
        }
        message.notificationEnvelope()?.let { notification ->
            postGaiaNotification(notification.id, notification.title, notification.body, notification.deepLink)
        }
    }

    private fun receivePrivateAlert(
        message: RemoteMessage,
        assignment: Boolean,
    ) {
        // Only Insight alerts have a foreground snackbar. Assignment pushes are independent of the visible chat.
        fun eligible() = assignment || !activeConversation.isAppForeground
        // Firebase invokes this callback on its worker thread. Bound the read before returning the service.
        runCatching {
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(INSIGHT_TIMEOUT_MS) {
                    if (!eligible()) return@withTimeoutOrNull
                    if (sessions.state.value == AuthSessionState.Restoring) sessions.restore()
                    val auth = sessions.state.value as? AuthSessionState.SignedIn ?: return@withTimeoutOrNull
                    val stillCurrent: suspend () -> Boolean = { authorized(auth) && eligible() }
                    if (CodeAlert.accepts(message.data["type"])) {
                        codePush.deliver(this@GaiaFirebaseMessagingService, message, auth, stillCurrent)
                    } else {
                        insightPush.deliver(this@GaiaFirebaseMessagingService, message, auth, stillCurrent)
                    }
                }
            }
        }
    }

    private suspend fun authorized(auth: AuthSessionState.SignedIn): Boolean {
        val current = sessions.state.value as? AuthSessionState.SignedIn
        return current?.sessionGeneration == auth.sessionGeneration &&
            current.authorizationSessionId == auth.authorizationSessionId &&
            settings.settings.first().pushNotificationsEnabled
    }

    private fun RemoteMessage.notificationEnvelope(): NotificationEnvelope? {
        val payload = FcmPayloadParser.parse(data, messageId, notification?.title, notification?.body) ?: return null
        val link = NotificationDeepLink.resolve(payload.url, payload.id, configuration.webBaseUrl)
        if (NotificationDeepLink.isInsightLink(link) || isActivityLink(link)) return null
        val conversationId = payload.conversationId ?: NotificationDeepLink.conversationId(payload.url)
        if (conversationId != null && activeConversation.isVisible(conversationId)) return null
        return NotificationEnvelope(
            id = payload.id,
            title = payload.title,
            body = payload.preview,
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
