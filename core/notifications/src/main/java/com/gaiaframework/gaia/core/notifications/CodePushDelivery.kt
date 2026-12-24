package com.gaiaframework.gaia.core.notifications

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.gaiaframework.code.CodeSessions
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.notifications.CodeAlert
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.google.firebase.messaging.RemoteMessage
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

private const val AUTHORITY = "code-alert"
private const val RECEIPTS = 128
private val notificationId = Regex("[A-Za-z0-9._:-]{1,160}")

fun isCodeAlertLink(uri: Uri) = uri.scheme == "gaia" && uri.host == AUTHORITY

private fun alertLink(id: String) =
    Uri
        .Builder()
        .scheme("gaia")
        .authority(AUTHORITY)
        .appendPath(id)
        .build()

data class CodeTap(
    val id: String,
    val sessionId: String,
)

/** FCM only signals a possible change. The restored account, inbox and current task determine what can open. */
@Singleton
class CodePushDelivery
    @Inject
    constructor(
        private val notifications: NotificationRepository,
        private val configuration: EnvironmentConfiguration,
        private val repositories: Provider<CodeSessions>,
    ) {
        private val seen = linkedSetOf<String>()

        suspend fun deliver(
            context: Context,
            message: RemoteMessage,
            owner: AuthSessionState.SignedIn,
            current: suspend () -> Boolean,
        ) {
            val payload = FcmPayloadParser.parse(message.data, null, null, null) ?: return
            if (!CodeAlert.accepts(payload.type) || !current()) return
            if (context.getSystemService(NotificationManager::class.java)?.canPostGaiaUpdates() != true) return
            post(context, owner, payload, current)
        }

        private suspend fun post(
            context: Context,
            owner: AuthSessionState.SignedIn,
            payload: FcmNotificationPayload,
            current: suspend () -> Boolean,
        ) {
            val link = alertLink(payload.id)
            val binding = configuration.insightTapBinding(owner, link.toString()) ?: return
            val target = authorized(payload.id, payload.url, payload.type) ?: return
            if (current() && receipt(binding)) {
                if (!context.postGaiaNotification(target.id, payload.title, payload.preview, link, binding)) {
                    synchronized(this) { seen.remove(binding) }
                }
            }
        }

        suspend fun currentTarget(
            intent: Intent,
            owner: AuthSessionState.SignedIn,
        ): CodeTap? {
            val id = verifiedId(intent, owner) ?: return null
            return authorized(id)
        }

        private fun verifiedId(
            intent: Intent,
            owner: AuthSessionState.SignedIn,
        ): String? {
            val link = intent.data ?: return null
            val id = link.lastPathSegment?.takeIf { it.matches(notificationId) } ?: return null
            val expected = configuration.insightTapBinding(owner, link.toString()) ?: return null
            return id.takeIf { link == alertLink(id) && intent.getStringExtra(INSIGHT_TAP_BINDING) == expected }
        }

        internal suspend fun authorized(
            id: String,
            path: String? = null,
            event: String? = null,
        ): CodeTap? {
            val task = unreadTarget(id, path) ?: return null
            val api = repositories.get()
            if (!api.capabilities().supported) return null
            val state = api.detail(task).state
            val matches =
                when (state) {
                    "review" -> event == null || event == "code.review"
                    "blocked", "failed" -> event == null || event == "code.attention"
                    else -> false
                }
            return if (matches) CodeTap(id, task) else null
        }

        private suspend fun unreadTarget(
            id: String,
            path: String?,
        ): String? {
            val row = notifications.notifications(false).singleOrNull { it.id == id } ?: return null
            if (row.read || row.archived) return null
            if (path != null && path != "/${row.href}") return null
            return CodeAlert.session(row.href)
        }

        @Synchronized
        private fun receipt(binding: String): Boolean {
            if (!seen.add(binding)) return false
            if (seen.size > RECEIPTS) seen.remove(seen.first())
            return true
        }
    }
