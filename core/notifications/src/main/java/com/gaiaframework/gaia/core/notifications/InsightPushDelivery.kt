package com.gaiaframework.gaia.core.notifications

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.features.currentPersonalTarget
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.insights.allowsInterruption
import com.google.firebase.messaging.RemoteMessage
import java.security.MessageDigest
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class InsightPushDelivery
    @Inject
    constructor(
        private val notifications: NotificationRepository,
        private val insights: InsightRepository,
        private val configuration: EnvironmentConfiguration,
    ) {
        private val seen = linkedSetOf<String>()

        /** A data message is a wake-up only. Validate its target under the current account before display. */
        suspend fun deliver(
            context: Context,
            message: RemoteMessage,
            owner: AuthSessionState.SignedIn,
            current: suspend () -> Boolean,
        ) {
            val payload = FcmPayloadParser.parse(message.data, null, null, null) ?: return
            val path = payload.insightPath() ?: return
            val link = NotificationDeepLink.resolve(path, payload.id)
            val binding = configuration.insightTapBinding(owner, link.toString()) ?: return
            if (!context.notificationsEnabled() || !current()) return
            if (authorized(payload.id, path.removePrefix("/")) && current() && firstReceipt(binding)) {
                context.postGaiaNotification(payload.id, payload.title, payload.preview, link, binding)
            }
        }

        /** Taps may arrive after a restart, logout, profile switch or withdrawal of access. */
        suspend fun isCurrentTap(
            intent: Intent,
            owner: AuthSessionState.SignedIn,
            id: String,
            target: String,
        ): Boolean {
            val link = intent.dataString ?: return false
            val expected = configuration.insightTapBinding(owner, link) ?: return false
            return intent.getStringExtra(INSIGHT_TAP_BINDING) == expected && authorized(id, target)
        }

        private fun FcmNotificationPayload.insightPath() = url?.takeIf { type == "insight.available" && it.matches(INSIGHT_PATH) }

        private fun Context.notificationsEnabled() = getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true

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
            return status.allowsInterruption(prefs) && prefs.push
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

internal const val INSIGHT_TAP_BINDING = "com.gaiaframework.gaia.INSIGHT_TAP_BINDING"

/** Use the durable OAuth session, never an access token, the user ID or an in-process counter. */
internal fun EnvironmentConfiguration.insightTapBinding(
    owner: AuthSessionState.SignedIn,
    link: String,
): String? {
    if (confirmedIssuer.isNullOrBlank() || serverGeneration.isNullOrBlank() || owner.authorizationSessionId.isBlank()) return null
    val input = listOf(confirmedIssuer, serverGeneration, apiBaseUrl, owner.authorizationSessionId, link).joinToString("\u0000")
    val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}
