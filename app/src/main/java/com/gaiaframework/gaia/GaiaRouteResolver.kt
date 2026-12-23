package com.gaiaframework.gaia

import java.net.URI

private val EXACT_ROUTES =
    mapOf(
        "identity" to GaiaRoute.Identity(),
        "insights" to GaiaRoute.Insights(),
        "activity" to GaiaRoute.Activity(),
        "insight-settings" to GaiaRoute.Insights(settings = true),
        "home" to GaiaRoute.Home,
        "chats" to GaiaRoute.Chats,
        "chat" to GaiaRoute.Chats,
        "voice" to GaiaRoute.Voice,
        "voice/call" to GaiaRoute.Voice,
        "voice/translate" to GaiaRoute.Voice,
        "create" to GaiaRoute.Create,
        "assistants" to GaiaRoute.Assistants,
        "agent-teams" to GaiaRoute.AgentTeams,
        "prompts" to GaiaRoute.Prompts,
        "projects" to GaiaRoute.Projects,
        "tasks" to GaiaRoute.Tasks,
        "watchers" to GaiaRoute.Watchers(),
        "workflows" to GaiaRoute.Workflows(),
        "library" to GaiaRoute.Media,
        "speech" to GaiaRoute.Speech,
        "transcription" to GaiaRoute.Transcription,
        "media" to GaiaRoute.Media,
        "translation" to GaiaRoute.Voice,
        "notifications" to GaiaRoute.Notifications,
        "integrations" to GaiaRoute.Integrations(),
        "devices" to GaiaRoute.Devices,
        "cameras" to GaiaRoute.Cameras(),
        "connected-devices" to GaiaRoute.Devices,
        "memory" to GaiaRoute.Memory,
        "account" to GaiaRoute.Account(),
        "account-access" to GaiaRoute.Account(),
        "settings" to GaiaRoute.Settings,
        "computers" to GaiaRoute.Computers,
        "api-keys" to GaiaRoute.ApiKeys,
        "status" to GaiaRoute.Settings,
    )

private val SETTINGS_ROUTES =
    mapOf(
        "" to GaiaRoute.Settings,
        "identity" to GaiaRoute.Identity(),
        "insights" to GaiaRoute.Insights(settings = true),
        "profile" to GaiaRoute.Settings,
        "general" to GaiaRoute.Settings,
        "personalization" to GaiaRoute.Settings,
        "tools" to GaiaRoute.Settings,
        "api-keys" to GaiaRoute.ApiKeys,
        "memory" to GaiaRoute.Memory,
        "speech" to GaiaRoute.Speech,
        "transcription" to GaiaRoute.Transcription,
        "notifications" to GaiaRoute.Notifications,
        "connected-devices" to GaiaRoute.Devices,
        "linked-accounts" to GaiaRoute.Account(),
        "account" to GaiaRoute.Account(),
        "integrations" to GaiaRoute.Integrations(),
    )

internal fun nativeGaiaRoute(request: String): GaiaRoute = knownGaiaRoute(request) ?: GaiaRoute.More

internal fun trustedGaiaWebRoute(
    value: String,
    trustedWebBaseUrl: String,
): GaiaRoute? {
    val candidate = runCatching { URI(value) }.getOrNull()
    val trusted = runCatching { URI(trustedWebBaseUrl) }.getOrNull()
    return if (candidate == null || trusted == null) null else resolveTrustedGaiaWebRoute(candidate, trusted)
}

private fun resolveTrustedGaiaWebRoute(
    candidate: URI,
    trusted: URI,
): GaiaRoute? {
    val trustedOrigin = trusted.safeOrigin()
    if (trustedOrigin == null || candidate.safeOrigin() != trustedOrigin) return null
    val path = candidate.rawPath.orEmpty().trimStart('/')
    return when {
        candidate.rawFragment != null -> candidate.rawFragment.toNativeSettingsRoute()
        path.isBlank() -> GaiaRoute.Chats
        else -> {
            val route =
                if (path.substringBefore('/') in setOf("watchers", "conversations", "chat", "library")) {
                    path +
                        candidate.rawQuery
                            ?.takeIf(String::isNotBlank)
                            ?.let { "?$it" }
                            .orEmpty()
                } else {
                    path
                }
            knownGaiaRoute(route)
        }
    }
}

private fun String.toNativeSettingsRoute(): GaiaRoute? {
    val normalized = trim().trimStart('/').lowercase()
    if (!normalized.startsWith("settings")) return null
    val section = normalized.substringAfter("settings", "").trimStart('/')
    return SETTINGS_ROUTES[section]
}

private fun URI.safeOrigin(): WebOrigin? {
    if (scheme != "https" || host.isNullOrBlank() || userInfo != null) return null
    return WebOrigin(scheme = scheme, host = host, port = port)
}

private fun knownGaiaRoute(request: String): GaiaRoute? {
    val normalized = request.trim().trimStart('/')
    if (normalized.contains("://")) return null
    return EXACT_ROUTES[normalized] ?: normalized.activityRoute() ?: normalized.insightsRoute() ?: detailGaiaRoute(normalized)
}

private fun detailGaiaRoute(route: String): GaiaRoute? =
    when {
        route.isBlank() -> GaiaRoute.Home
        route.startsWith("computer-desktop/") -> route.toComputerDesktopRoute()

        route.startsWith("chat/") -> GaiaRoute.Chat(route)
        route.startsWith("conversations/") -> route.toConversationGaiaRoute()
        route.startsWith("connected-devices/") -> GaiaRoute.Devices
        route.startsWith("account-access/") -> GaiaRoute.Account()
        route.startsWith("library?") -> route.libraryRoute()
        else -> itemGaiaRoute(route)
    }

private fun itemGaiaRoute(route: String): GaiaRoute? =
    when {
        route.startsWith("workflow-executions/") -> workflowExecutionRoute(route)
        route.startsWith("watchers") -> watcherRoute(route)
        route.startsWith("identity/") -> route.identityRoute()
        route.startsWith("media/") -> route.substringAfter("media/").nativeItemId()?.let { GaiaRoute.MediaItem(it) }
        route.startsWith("cameras/") -> route.substringAfter("cameras/").nativeItemId()?.let { GaiaRoute.Cameras(it) }
        else -> null
    }

private val watcherCheckPath = Regex("watchers/([A-Za-z0-9_:-][A-Za-z0-9._:-]{0,159})/checks/([A-Za-z0-9_:-][A-Za-z0-9._:-]{0,159})")

internal fun identityPath(
    assistantId: String?,
    projectId: String?,
): String =
    if (projectId != null) "identity/${assistantId ?: "@me"}/project/$projectId" else assistantId?.let { "identity/$it" } ?: "identity"

private fun String.libraryRoute(): GaiaRoute =
    substringAfter('?')
        .split('&')
        .firstOrNull { it.startsWith("video=") || it.startsWith("music=") }
        ?.substringAfter('=')
        ?.nativeItemId()
        ?.let { GaiaRoute.MediaItem(it) }
        ?: GaiaRoute.Media

private fun String.identityRoute(): GaiaRoute.Identity? {
    val path = substringAfter("identity/")
    if (!path.contains('/')) return path.nativeItemId()?.let { GaiaRoute.Identity(it) }
    val owner = path.substringBefore("/project/")
    val project = path.substringAfter("/project/", "").nativeItemId() ?: return null
    return if (owner == "@me") GaiaRoute.Identity(projectId = project) else owner.nativeItemId()?.let { GaiaRoute.Identity(it, project) }
}

private fun watcherRoute(route: String): GaiaRoute.Watchers? {
    if (route.startsWith("watchers?watcher=")) {
        return route.substringAfter("watcher=").nativeItemId()?.let { GaiaRoute.Watchers(it) }
    }
    return watcherCheckRoute(route)
}

private fun watcherCheckRoute(route: String): GaiaRoute.Watchers? =
    watcherCheckPath.matchEntire(route)?.destructured?.let { (watcherId, checkId) -> GaiaRoute.Watchers(watcherId, checkId = checkId) }

private fun workflowExecutionRoute(route: String): GaiaRoute? =
    route.substringAfter("workflow-executions/").nativeItemId()?.let { GaiaRoute.Workflows(it) }

private val computerWorkspaceId = Regex("[A-Za-z0-9_-]{1,128}")

private fun String.toComputerDesktopRoute(): GaiaRoute.ComputerDesktop? {
    val workspaceId = substringAfter("computer-desktop/")
    return if (computerWorkspaceId.matches(workspaceId)) GaiaRoute.ComputerDesktop(workspaceId) else null
}

private fun String.toConversationGaiaRoute(): GaiaRoute.Chat? {
    val conversationId = substringAfter("conversations/").substringBefore('?').takeIf(String::isNotBlank) ?: return null
    val query = substringAfter('?', "").takeIf(String::isNotBlank)?.let { "?$it" }.orEmpty()
    return GaiaRoute.Chat("chat/$conversationId$query")
}

private data class WebOrigin(
    val scheme: String,
    val host: String,
    val port: Int,
)

private fun String.nativeItemId(): String? = takeIf { it.matches(Regex("[A-Za-z0-9._:-]{1,160}")) }
