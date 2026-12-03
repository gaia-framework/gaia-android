package com.gaiaframework.gaia.core.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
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
            showNotification(notification.id, notification.title, notification.body, notification.deepLink)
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
            deepLink = NotificationDeepLink.resolve(payload.url, payload.id),
        )
    }

    private fun showNotification(
        id: String,
        title: String,
        body: String,
        deepLink: Uri,
    ) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "GAIA updates", NotificationManager.IMPORTANCE_DEFAULT))
        val launchIntent =
            packageManager.getLaunchIntentForPackage(packageName)?.apply {
                action = Intent.ACTION_VIEW
                data = deepLink
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            } ?: return
        val pendingIntent =
            PendingIntent.getActivity(
                this,
                id.hashCode(),
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()
        manager.notify(id.hashCode(), notification)
    }

    private data class NotificationEnvelope(
        val id: String,
        val title: String,
        val body: String,
        val deepLink: Uri,
    )

    private companion object {
        const val CHANNEL_ID = "gaia_updates"
    }
}
