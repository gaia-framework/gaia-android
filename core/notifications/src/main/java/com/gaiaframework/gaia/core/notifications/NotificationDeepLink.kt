package com.gaiaframework.gaia.core.notifications

import android.net.Uri

object NotificationDeepLink {
    fun resolve(
        rawUrl: String?,
        notificationId: String,
    ): Uri {
        val parsed =
            rawUrl?.trim()?.takeIf(String::isNotEmpty)?.let { url ->
                // Android Uri can mistake a colon in a relative query value for a scheme separator.
                Uri.parse(if (url.startsWith("/watchers?")) "$APP_SCHEME:/$url" else url)
            }
        val watcher = parsed?.takeIf { it.isWatcherLink() }?.getQueryParameter("watcher")?.safeIdentifier()
        if (watcher != null) {
            return Uri
                .Builder()
                .scheme(APP_SCHEME)
                .authority("watchers")
                .appendQueryParameter("watcher", watcher)
                .appendQueryParameter(NOTIFICATION_ID, notificationId)
                .build()
        }
        val conversationId = parsed?.conversationId()
        if (conversationId != null) {
            return Uri
                .Builder()
                .scheme(APP_SCHEME)
                .authority(CHAT_HOST)
                .appendPath(conversationId)
                .copyQueryParameter(parsed, RUN_ID)
                .copyQueryParameter(parsed, APPROVAL_REQUEST_ID)
                .appendQueryParameter(NOTIFICATION_ID, notificationId)
                .build()
        }
        if (parsed?.scheme == APP_SCHEME && parsed.host in TRUSTED_APP_HOSTS) {
            return parsed.buildUpon().appendQueryParameter(NOTIFICATION_ID, notificationId).build()
        }
        return Uri
            .Builder()
            .scheme(APP_SCHEME)
            .authority(NOTIFICATIONS_HOST)
            .appendQueryParameter(NOTIFICATION_ID, notificationId)
            .build()
    }

    fun conversationId(rawUrl: String?): String? =
        rawUrl
            ?.trim()
            ?.takeIf(String::isNotEmpty)
            ?.let(Uri::parse)
            ?.conversationId()

    private fun Uri.isWatcherLink(): Boolean =
        when (scheme) {
            APP_SCHEME -> authority == "watchers" && path.isNullOrEmpty()
            "https" -> host in TRUSTED_HTTPS_HOSTS && path == "/watchers"
            null -> authority == null && path == "/watchers"
            else -> false
        }

    private fun Uri.conversationId(): String? {
        if (scheme == APP_SCHEME && host == CHAT_HOST) return pathSegments.firstOrNull()?.safeIdentifier()
        if (scheme != null && scheme != "https") return null
        if (scheme == "https" && host !in TRUSTED_HTTPS_HOSTS) return null
        val index = pathSegments.indexOf(CONVERSATIONS_SEGMENT)
        return if (index >= 0) pathSegments.getOrNull(index + 1)?.safeIdentifier() else null
    }

    private fun Uri.Builder.copyQueryParameter(
        source: Uri,
        name: String,
    ): Uri.Builder = apply { source.getQueryParameter(name)?.safeIdentifier()?.let { appendQueryParameter(name, it) } }

    private fun String.safeIdentifier(): String? = takeIf { it.matches(IDENTIFIER) }

    private val IDENTIFIER = Regex("[A-Za-z0-9._:-]{1,160}")
    private val TRUSTED_HTTPS_HOSTS = setOf("api.gaiaframework.com", "chat.gaiaframework.com")
    private val TRUSTED_APP_HOSTS = setOf(CHAT_HOST, NOTIFICATIONS_HOST, "settings", "account-access", "connected-devices")
    private const val APP_SCHEME = "gaia"
    private const val CHAT_HOST = "chat"
    private const val NOTIFICATIONS_HOST = "notifications"
    private const val CONVERSATIONS_SEGMENT = "conversations"
    private const val RUN_ID = "runId"
    private const val APPROVAL_REQUEST_ID = "approvalRequestId"
    private const val NOTIFICATION_ID = "notificationId"
}
