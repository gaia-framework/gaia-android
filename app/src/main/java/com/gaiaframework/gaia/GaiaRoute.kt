package com.gaiaframework.gaia

import androidx.navigation3.runtime.NavKey
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.feature.shell.TopLevelDestination
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
internal sealed interface GaiaRoute : NavKey {
    @Serializable
    data object Home : GaiaRoute

    @Serializable
    data object Chats : GaiaRoute

    @Serializable
    data class Chat(
        val initialRoute: String,
        val requestGeneration: Long = 0,
        @Transient val deskPrompt: String? = null,
    ) : GaiaRoute

    @Serializable
    data object Voice : GaiaRoute

    @Serializable
    data class VoiceCall(
        val requestGeneration: Long,
    ) : GaiaRoute

    @Serializable
    data object Create : GaiaRoute

    @Serializable
    data object Assistants : GaiaRoute

    @Serializable
    data object AgentTeams : GaiaRoute

    @Serializable
    data object Prompts : GaiaRoute

    @Serializable
    data object Speech : GaiaRoute

    @Serializable
    data object Transcription : GaiaRoute

    @Serializable
    data object Media : GaiaRoute

    @Serializable
    data class MediaItem(
        val id: String,
    ) : GaiaRoute

    @Serializable
    data class Cameras(
        val deviceId: String? = null,
    ) : GaiaRoute

    @Serializable
    data object More : GaiaRoute

    @Serializable
    data object Computers : GaiaRoute

    @Serializable
    data class ComputerDesktop(
        val workspaceId: String,
    ) : GaiaRoute

    data object Tasks : GaiaRoute

    @Serializable
    data class Watchers(
        val id: String? = null,
        val requestGeneration: Long = 0,
        val checkId: String? = null,
    ) : GaiaRoute

    @Serializable
    data class Workflows(
        val executionId: String? = null,
        val requestGeneration: Long = 0,
    ) : GaiaRoute

    @Serializable
    data object Projects : GaiaRoute

    @Serializable
    data class Code(
        val sessionId: String? = null,
        val requestGeneration: Long = 0,
        val fromChat: Boolean = false,
    ) : GaiaRoute

    @Serializable
    data object Notifications : GaiaRoute

    @Serializable
    data class Integrations(
        val externalReturn: NativeExternalReturn? = null,
        val fromCode: Boolean = false,
    ) : GaiaRoute

    @Serializable
    data object Devices : GaiaRoute

    @Serializable
    data object Memory : GaiaRoute

    @Serializable
    data class Activity(
        val id: String? = null,
        val requestGeneration: Long = 0,
    ) : GaiaRoute

    @Serializable
    data class Insights(
        val id: String? = null,
        val projectId: String? = null,
        val assistantId: String? = null,
        val settings: Boolean = false,
        val requestGeneration: Long = 0,
    ) : GaiaRoute

    @Serializable
    data class Identity(
        val assistantId: String? = null,
        val projectId: String? = null,
    ) : GaiaRoute

    @Serializable
    data class Account(
        val externalReturn: NativeExternalReturn? = null,
    ) : GaiaRoute

    @Serializable
    data object Settings : GaiaRoute

    @Serializable
    data object DeskTools : GaiaRoute

    @Serializable
    data object ApiKeys : GaiaRoute
}

internal fun TopLevelDestination.route(): GaiaRoute =
    when (this) {
        TopLevelDestination.HOME -> GaiaRoute.Home
        TopLevelDestination.CHATS -> GaiaRoute.Chats
        TopLevelDestination.VOICE -> GaiaRoute.Voice
        TopLevelDestination.CREATE -> GaiaRoute.Create
        TopLevelDestination.MORE -> GaiaRoute.More
    }

internal fun GaiaRoute.topLevelDestination(): TopLevelDestination =
    when (this) {
        GaiaRoute.Home -> TopLevelDestination.HOME
        GaiaRoute.Chats, is GaiaRoute.Chat -> TopLevelDestination.CHATS
        GaiaRoute.Voice, is GaiaRoute.VoiceCall -> TopLevelDestination.VOICE
        GaiaRoute.Create, GaiaRoute.Assistants, GaiaRoute.AgentTeams, GaiaRoute.Prompts, GaiaRoute.Speech,
        GaiaRoute.Transcription, GaiaRoute.Media, is GaiaRoute.MediaItem,
        ->
            TopLevelDestination.CREATE
        GaiaRoute.More,
        GaiaRoute.Tasks,
        is GaiaRoute.Watchers,
        is GaiaRoute.Workflows,
        GaiaRoute.Projects,
        is GaiaRoute.Code,
        GaiaRoute.Notifications,
        is GaiaRoute.Integrations,
        GaiaRoute.Devices,
        is GaiaRoute.Cameras,
        GaiaRoute.Memory,
        is GaiaRoute.Identity,
        is GaiaRoute.Insights,
        is GaiaRoute.Activity,
        is GaiaRoute.Account,
        GaiaRoute.Settings,
        GaiaRoute.DeskTools,
        GaiaRoute.Computers,
        is GaiaRoute.ComputerDesktop,
        GaiaRoute.ApiKeys,
        -> TopLevelDestination.MORE
    }

internal fun MutableList<NavKey>.replaceWith(route: GaiaRoute) {
    clear()
    add(route)
}

internal fun nativeActionRoute(
    requested: String,
    generation: Long = System.nanoTime(),
): GaiaRoute {
    if (requested.startsWith("activity-request/")) {
        requested.substringAfter('/').toLongOrNull()?.let { return GaiaRoute.Activity(requestGeneration = it) }
    }
    if (requested.startsWith("activity-insights/")) {
        requested.activityInsightRoute()?.let { return it }
    }
    codeRoute(requested, generation)?.let { return it }
    val destination = if (requested == "code/github") GaiaRoute.Integrations(fromCode = true) else nativeGaiaRoute(requested)
    return if (destination is GaiaRoute.Chat && requested.substringBefore('?') == "chat/new") {
        destination.copy(requestGeneration = generation)
    } else {
        destination
    }
}

internal fun GaiaRoute.markChatHandoff(source: NavKey): GaiaRoute {
    val chat = source is GaiaRoute.Chat || source == GaiaRoute.Chats
    return if (this is GaiaRoute.Code && sessionId != null && chat) copy(fromChat = true) else this
}

private fun codeRoute(
    requested: String,
    generation: Long,
): GaiaRoute.Code? =
    if (requested == "code") {
        GaiaRoute.Code()
    } else {
        com.gaiaframework.gaia.core.domain.notifications.CodeAlert
            .session(requested)
            ?.let { GaiaRoute.Code(it, generation) }
    }

internal fun GaiaRoute.Integrations.codeReturnAction(openRoute: (String) -> Unit): (() -> Unit)? =
    if (fromCode) ({ openRoute("code") }) else null

internal fun MutableList<NavKey>.navigateTo(route: GaiaRoute) {
    val existingIndex = indexOfLast { it == route }
    if (existingIndex < 0) {
        add(route)
        return
    }
    while (lastIndex > existingIndex) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.popDestination(onRootBack: () -> Unit = {}) {
    if (size > 1) removeAt(lastIndex) else onRootBack()
}
