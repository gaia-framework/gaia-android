package com.gaiaframework.gaia

import android.net.Uri
import androidx.navigation3.runtime.NavKey
import com.gaiaframework.gaia.core.model.NativeExternalFlow
import com.gaiaframework.gaia.core.notifications.NotificationDeepLink
import com.gaiaframework.gaia.core.notifications.isActivityLink

internal fun isOAuthCallback(uri: Uri): Boolean = uri.path == "/oauth/native/android/callback"

internal fun GaiaRoute.withCodeReturn(previous: NavKey?): GaiaRoute =
    if (this is GaiaRoute.Integrations &&
        (previous as? GaiaRoute.Integrations)?.fromCode == true &&
        externalReturn?.provider in setOf("github", "github-install", "github-discover")
    ) {
        copy(fromCode = true)
    } else {
        this
    }

internal fun deepLinkRoute(
    uri: Uri?,
    webOrigin: String? = null,
): String = uri?.toGaiaRoute(webOrigin).orEmpty()

internal fun DeepLinkRequest.toRoute(): GaiaRoute {
    if (sessionGeneration != null && codeSession != null) return GaiaRoute.Code(codeSession, generation)
    nativeReturn?.let { result ->
        return when (result.flow) {
            NativeExternalFlow.ACCOUNT_ACCESS -> GaiaRoute.Account(result)
            NativeExternalFlow.INTEGRATION -> GaiaRoute.Integrations(result)
        }
    }
    return nativeDeepLinkRoute(deepLinkRoute(uri, webOrigin), generation)
}

internal fun nativeDeepLinkRoute(
    route: String,
    generation: Long,
): GaiaRoute {
    val destination = nativeGaiaRoute(route)
    return when {
        route == "voice/call" -> GaiaRoute.VoiceCall(generation)
        destination is GaiaRoute.Activity -> destination.copy(requestGeneration = generation)
        destination is GaiaRoute.Insights -> destination.copy(requestGeneration = generation)
        destination is GaiaRoute.Chat -> destination.copy(requestGeneration = generation)
        else -> destination.withExecutionGeneration(generation)
    }
}

private fun GaiaRoute.withExecutionGeneration(generation: Long): GaiaRoute =
    when {
        this is GaiaRoute.Watchers && id != null -> copy(requestGeneration = generation)
        this is GaiaRoute.Workflows && executionId != null -> copy(requestGeneration = generation)
        else -> this
    }

private fun Uri.toGaiaRoute(webOrigin: String?): String =
    if (isActivityLink(this)) NotificationDeepLink.activityPath(this, webOrigin) ?: "notifications" else toLegacyRoute(webOrigin)

private fun Uri.toLegacyRoute(webOrigin: String?): String =
    when {
        isWatcherLink() ->
            getQueryParameter("watcher")?.let { "watchers?watcher=$it" } ?: "watchers"
        NotificationDeepLink.isInsightLink(this) -> insightRoute(webOrigin)
        isWorkflowLink() -> workflowRoute(webOrigin)
        scheme == "gaia" -> customSchemeRoute()
        pathSegments.firstOrNull() == "conversations" -> conversationRoute()
        else -> pathSegments.firstOrNull().orEmpty()
    }

private fun Uri.insightRoute(webOrigin: String?): String =
    NotificationDeepLink.insightId(this, webOrigin)?.let { "insights/$it" }
        ?: if (NotificationDeepLink.isInsightInbox(this, webOrigin)) "insights" else "notifications"

private fun Uri.isWatcherLink(): Boolean = scheme == "gaia" && host == "watchers" || path == "/watchers"

private fun Uri.customSchemeRoute(): String =
    buildString {
        append(host.orEmpty())
        pathSegments.filter(String::isNotBlank).forEach { segment -> append('/').append(segment) }
        if (host == "chat") encodedQuery?.takeIf(String::isNotBlank)?.let { append('?').append(it) }
    }

private fun Uri.conversationRoute(): String =
    pathSegments
        .getOrNull(1)
        ?.let { conversationId -> "chat/$conversationId${encodedQuery?.let { query -> "?$query" }.orEmpty()}" }
        .orEmpty()

internal fun Uri.isWorkflowLink(): Boolean = NotificationDeepLink.isWorkflowLink(this)

private fun Uri.workflowRoute(webOrigin: String?): String =
    com.gaiaframework.gaia.core.notifications.NotificationDeepLink
        .workflowExecutionId(this, webOrigin)
        ?.let { "workflow-executions/" + it }
        ?: "notifications"
