package com.gaiaframework.gaia.core.notifications

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.domain.features.InsightAlert
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.features.currentAlert
import com.gaiaframework.gaia.core.domain.features.recordReceipt
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.google.firebase.messaging.RemoteMessage
import java.security.MessageDigest
import java.util.Base64
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
class InsightPushDelivery
    @Inject
    constructor(
        private val notifications: NotificationRepository,
        // The singleton can be created before restore. Bind each operation to its restored session.
        private val repositories: Provider<InsightRepository>,
        private val configuration: EnvironmentConfiguration,
        private val activities: Provider<ActivityRepository>,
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
            if (!context.notificationsEnabled() || !current()) return
            deliverCurrent(context, owner, current, payload)
        }

        private suspend fun deliverCurrent(
            context: Context,
            owner: AuthSessionState.SignedIn,
            current: suspend () -> Boolean,
            payload: FcmNotificationPayload,
        ) {
            val path = payload.privatePath() ?: return
            val link = NotificationDeepLink.resolve(path, payload.id)
            val binding = configuration.insightTapBinding(owner, link.toString()) ?: return
            val insights = repositories.get()
            val alert = insights.authorized(payload.id, path.removePrefix("/")) ?: return
            if (current() && firstReceipt(binding)) {
                if (!context.postGaiaNotification(payload.id, payload.title, payload.preview, link, binding)) {
                    synchronized(this) { seen.remove(binding) }
                } else if (current()) {
                    insights.recordReceipt(alert)
                }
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
            val canonical = NotificationDeepLink.resolve("/$target", id).toString()
            if (canonical != link || intent.getStringExtra(INSIGHT_TAP_BINDING) != expected) return false
            return repositories.get().authorized(id, target) != null
        }

        private fun FcmNotificationPayload.privatePath() =
            when (type) {
                ACTIVITY_UPDATE -> url
                "insight.available" -> url?.takeIf { it.matches(INSIGHT_PATH) }
                else -> null
            }

        private fun Context.notificationsEnabled() = getSystemService(NotificationManager::class.java)?.canPostGaiaUpdates() == true

        private suspend fun InsightRepository.authorized(
            id: String,
            target: String,
        ): InsightAlert? {
            val row = notifications.notifications(false).firstOrNull { it.id == id } ?: return null
            if (row.read || row.archived || row.href != target) return null
            if (target.startsWith("activity/")) {
                return currentAssignmentAlert(activities.get(), row, target.substringAfter('/'))
            }
            return currentAlert(target, id, push = true)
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
