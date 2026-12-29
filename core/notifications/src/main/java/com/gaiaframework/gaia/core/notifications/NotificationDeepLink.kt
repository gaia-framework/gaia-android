package com.gaiaframework.gaia.core.notifications

import android.net.Uri

private const val WORKFLOW_EXECUTIONS = "workflow-executions"

private fun Uri.effectivePort() = if (port < 0) 443 else port

// Match the native route normalizer before validating the raw authority and encoded path.
internal fun String?.isInsightRoutePrefix(): Boolean =
    when (this?.trim()?.trimStart('/')?.substringBefore('/')) {
        "insights", "insights-project", "insights-assistant" -> true
        else -> false
    }

private fun Uri.canonicalPath(): Boolean {
    val rawPath = encodedPath ?: return false
    return fragment == null && !rawPath.endsWith('/') && !rawPath.contains("//")
}

private fun Uri.matchesOrigin(trusted: Uri): Boolean =
    trusted.scheme == "https" && host == trusted.host && effectivePort() == trusted.effectivePort()

fun isActivityLink(uri: Uri): Boolean = uri.isHierarchical && (uri.host == "activity" || uri.pathSegments.firstOrNull() == "activity")

private fun String?.workflowRoutePrefix(): Boolean = this?.trim()?.trimStart('/')?.substringBefore('/') == WORKFLOW_EXECUTIONS

object NotificationDeepLink {
    fun resolve(
        rawUrl: String?,
        notificationId: String,
        webOrigin: String? = null,
    ): Uri {
        val parsed =
            rawUrl?.trim()?.takeIf(String::isNotEmpty)?.let { url ->
                // Android Uri can mistake a colon in a relative query value for a scheme separator.
                Uri.parse(if (url.startsWith("/watchers?")) "$APP_SCHEME:/$url" else url)
            }
        if (parsed != null && isActivityLink(parsed)) {
            val target = activityPath(parsed, webOrigin) ?: return resolveNotification(null, notificationId)
            return Uri
                .parse("gaia://$target")
                .buildUpon()
                .appendQueryParameter(NOTIFICATION_ID, notificationId)
                .build()
        }
        if (parsed != null && isInsightLink(parsed)) return resolveInsight(parsed, notificationId, webOrigin)
        return resolveLegacy(parsed, notificationId, webOrigin)
    }

    private fun resolveInsight(
        parsed: Uri,
        notificationId: String,
        webOrigin: String?,
    ): Uri {
        if (isInsightInbox(parsed, webOrigin)) {
            return Uri
                .Builder()
                .scheme(APP_SCHEME)
                .authority("insights")
                .appendQueryParameter(NOTIFICATION_ID, notificationId)
                .build()
        }
        val id = insightId(parsed, webOrigin) ?: return resolveNotification(null, notificationId)
        return Uri
            .Builder()
            .scheme(APP_SCHEME)
            .authority("insights")
            .appendPath(id)
            .appendQueryParameter(NOTIFICATION_ID, notificationId)
            .build()
    }

    private fun resolveLegacy(
        parsed: Uri?,
        notificationId: String,
        webOrigin: String?,
    ): Uri =
        parsed?.let { workflowExecutionId(it, webOrigin) }?.let {
            Uri
                .Builder()
                .scheme(APP_SCHEME)
                .authority(WORKFLOW_EXECUTIONS)
                .appendPath(it)
                .appendQueryParameter(NOTIFICATION_ID, notificationId)
                .build()
        } ?: resolveNotification(parsed?.takeUnless(::isWorkflowLink), notificationId)

    private fun resolveNotification(
        parsed: Uri?,
        notificationId: String,
    ): Uri {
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
            ?.takeUnless(::isInsightLink)
            ?.takeUnless(::isWorkflowLink)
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

    fun activityPath(
        uri: Uri,
        webOrigin: String?,
    ): String? {
        if (!isActivityLink(uri) || uri.fragment != null || uri.userInfo != null) return null
        val target =
            when {
                uri.scheme == APP_SCHEME && uri.encodedAuthority == "activity" -> "activity" + uri.encodedPath.orEmpty()
                uri.trustedInsightOrigin(webOrigin) -> uri.encodedPath?.removePrefix("/")
                else -> null
            }
        return target?.takeIf { it.matches(Regex("activity(/[A-Za-z0-9_-]{1,160})?")) }
    }

    fun isInsightLink(uri: Uri): Boolean =
        uri.isHierarchical &&
            (uri.host.isInsightRoutePrefix() || uri.pathSegments.firstOrNull(String::isNotBlank).isInsightRoutePrefix())

    fun isInsightInbox(
        uri: Uri,
        webOrigin: String?,
    ): Boolean {
        if (!uri.isHierarchical || uri.fragment != null) return false
        return if (uri.scheme == APP_SCHEME) {
            uri.encodedAuthority == "insights" && uri.encodedPath.isNullOrEmpty()
        } else {
            uri.encodedPath == "/insights" && uri.trustedInsightOrigin(webOrigin)
        }
    }

    private fun Uri.trustedInsightOrigin(webOrigin: String?): Boolean {
        if (scheme == null || webOrigin.isNullOrBlank()) return trustedWorkflowOrigin(webOrigin)
        return scheme == "https" && userInfo == null && matchesOrigin(Uri.parse(webOrigin))
    }

    fun insightId(
        uri: Uri,
        webOrigin: String? = null,
    ): String? {
        if (!uri.canonicalPath()) return null
        val path = uri.encodedPath ?: return null
        val id =
            when {
                uri.scheme == APP_SCHEME && uri.encodedAuthority == "insights" -> path.removePrefix("/")
                path.startsWith("/insights/") && uri.trustedInsightOrigin(webOrigin) -> path.removePrefix("/insights/")
                else -> null
            }
        return id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,160}")) }
    }

    fun isWorkflowLink(uri: Uri): Boolean =
        uri.isHierarchical && (uri.host.workflowRoutePrefix() || uri.pathSegments.firstOrNull().workflowRoutePrefix())

    fun workflowExecutionId(
        uri: Uri,
        webOrigin: String? = null,
    ): String? {
        if (!uri.canonicalPath()) return null
        val segments = uri.pathSegments
        val candidate =
            when {
                uri.scheme == APP_SCHEME && uri.encodedAuthority == WORKFLOW_EXECUTIONS -> segments.singleOrNull()
                segments.size == 2 && segments.first() == WORKFLOW_EXECUTIONS && uri.trustedWorkflowOrigin(webOrigin) -> segments.last()
                else -> null
            }
        return candidate?.safeIdentifier()?.takeUnless { it == "." || it == ".." }
    }

    private fun Uri.trustedWorkflowOrigin(webOrigin: String?): Boolean {
        if (scheme == null) return authority == null
        if (scheme != "https" || userInfo != null) return false
        return host in TRUSTED_HTTPS_HOSTS && effectivePort() == 443 || webOrigin?.let(Uri::parse)?.let { matchesOrigin(it) } == true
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
