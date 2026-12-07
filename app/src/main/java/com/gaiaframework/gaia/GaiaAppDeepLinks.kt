package com.gaiaframework.gaia

import android.net.Uri
import com.gaiaframework.gaia.core.model.NativeExternalFlow

internal fun deepLinkRoute(
    uri: Uri?,
    webOrigin: String? = null,
): String = uri?.toGaiaRoute(webOrigin).orEmpty()

internal fun DeepLinkRequest.toRoute(): GaiaRoute {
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
        destination is GaiaRoute.Chat -> destination.copy(requestGeneration = generation)
        destination is GaiaRoute.Watchers && destination.id != null -> destination.copy(requestGeneration = generation)
        destination is GaiaRoute.Workflows && destination.executionId != null -> destination.copy(requestGeneration = generation)
        else -> destination
    }
}

private fun Uri.toGaiaRoute(webOrigin: String?): String =
    when {
        isWatcherLink() ->
            getQueryParameter("watcher")?.let { "watchers?watcher=$it" } ?: "watchers"
        isWorkflowLink() -> workflowRoute(webOrigin)
        scheme == "gaia" -> customSchemeRoute()
        pathSegments.firstOrNull() == "conversations" -> conversationRoute()
        else -> pathSegments.firstOrNull().orEmpty()
    }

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

internal fun Uri.isWorkflowLink(): Boolean =
    isHierarchical && (host.workflowRoutePrefix() || pathSegments.firstOrNull().workflowRoutePrefix())

private fun String?.workflowRoutePrefix(): Boolean = this?.trim()?.trimStart('/')?.substringBefore('/') == "workflow-executions"

private fun Uri.workflowRoute(webOrigin: String?): String =
    com.gaiaframework.gaia.core.notifications.NotificationDeepLink
        .workflowExecutionId(this, webOrigin)
        ?.let { "workflow-executions/" + it }
        ?: "notifications"
