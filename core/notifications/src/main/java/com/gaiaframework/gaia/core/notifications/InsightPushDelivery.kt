package com.gaiaframework.gaia.core.notifications

import android.app.NotificationManager
import android.content.Context
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.features.currentPersonalTarget
import com.google.firebase.messaging.RemoteMessage
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class InsightPushDelivery
    @Inject
    constructor(
        private val notifications: NotificationRepository,
        private val insights: InsightRepository,
    ) {
        private val seen = linkedSetOf<String>()

        /** A data message is a wake-up only. Validate its target under the current account before display. */
        suspend fun deliver(
            context: Context,
            message: RemoteMessage,
            current: suspend () -> Boolean,
        ) {
            val payload = FcmPayloadParser.parse(message.data, null, null, null) ?: return
            val path = payload.insightPath() ?: return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (!manager.areNotificationsEnabled() || !current()) return
            if (authorized(payload.id, path.removePrefix("/")) && current() && firstReceipt(payload.id)) {
                context.postGaiaNotification(payload.id, payload.title, payload.preview, NotificationDeepLink.resolve(path, payload.id))
            }
        }

        private fun FcmNotificationPayload.insightPath() = url?.takeIf { type == "insight.available" && it.matches(INSIGHT_PATH) }

        private suspend fun authorized(
            id: String,
            target: String,
        ): Boolean {
            val row = notifications.notifications(false).firstOrNull { it.id == id } ?: return false
            if (row.read || row.archived || row.href != target) return false
            return pushAllowed() && insights.currentPersonalTarget(target)
        }

        private suspend fun pushAllowed(): Boolean {
            val status = insights.status()
            if (!status.canNotify) return false
            val prefs = insights.preferences()
            return prefs.enabled && !prefs.paused && prefs.push
        }

        @Synchronized
        private fun firstReceipt(id: String): Boolean {
            if (!seen.add(id)) return false
            if (seen.size > RECENT_LIMIT) seen.remove(seen.first())
            return true
        }

        companion object {
            private const val RECENT_LIMIT = 128
            private val INSIGHT_PATH = Regex("/insights(?:/[A-Za-z0-9_-]{1,160})?")
        }
    }
