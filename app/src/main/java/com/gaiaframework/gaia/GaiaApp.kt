package com.gaiaframework.gaia

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.designsystem.GaiaPageTheme
import com.gaiaframework.gaia.core.domain.features.ImageMediaRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.GoogleDownloadLink
import com.gaiaframework.gaia.core.model.MicrosoftDownloadLink
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.model.shouldClearPrivateMedia
import com.gaiaframework.gaia.core.ui.LocalGeneratedImageTools
import com.gaiaframework.gaia.core.ui.LocalImageEditDraft
import com.gaiaframework.gaia.core.ui.LocalImageMediaRepository
import com.gaiaframework.gaia.core.ui.LocalNavigationGuard
import com.gaiaframework.gaia.core.ui.LocalOpenSavedMedia
import com.gaiaframework.gaia.core.ui.LocalOpenToolSettings
import com.gaiaframework.gaia.core.ui.LocalVideoMediaRepository
import com.gaiaframework.gaia.core.ui.companion.CompanionHost
import com.gaiaframework.gaia.core.ui.companion.CompanionOverlay
import com.gaiaframework.gaia.core.ui.rememberHostedAuthTab
import com.gaiaframework.gaia.core.ui.voice.LocalVoiceSubagentInspector
import com.gaiaframework.gaia.feature.account.AccountScreen
import com.gaiaframework.gaia.feature.assistants.AgentTeamsScreen
import com.gaiaframework.gaia.feature.assistants.AssistantsScreen
import com.gaiaframework.gaia.feature.auth.SignInScreen
import com.gaiaframework.gaia.feature.auth.SignInServer
import com.gaiaframework.gaia.feature.chats.ChatCodeNavigation
import com.gaiaframework.gaia.feature.chats.ChatScreenNavigation
import com.gaiaframework.gaia.feature.chats.ChatsScreen
import com.gaiaframework.gaia.feature.chats.GoogleDownloadSessionScope
import com.gaiaframework.gaia.feature.chats.LocalGoogleDownload
import com.gaiaframework.gaia.feature.code.CodeEntry
import com.gaiaframework.gaia.feature.code.CodeScreen
import com.gaiaframework.gaia.feature.code.LinkedCodeTask
import com.gaiaframework.gaia.feature.code.connection.OpenCode
import com.gaiaframework.gaia.feature.devices.DevicesScreen
import com.gaiaframework.gaia.feature.home.HomeScreen
import com.gaiaframework.gaia.feature.integrations.GoogleIntegrationSessionScope
import com.gaiaframework.gaia.feature.integrations.IntegrationsScreen
import com.gaiaframework.gaia.feature.media.MediaScreen
import com.gaiaframework.gaia.feature.memory.MemoryScreen
import com.gaiaframework.gaia.feature.notifications.NotificationsScreen
import com.gaiaframework.gaia.feature.prompts.PromptsScreen
import com.gaiaframework.gaia.feature.settings.SettingsScreen
import com.gaiaframework.gaia.feature.shell.AdaptiveShell
import com.gaiaframework.gaia.feature.shell.CreateHubScreen
import com.gaiaframework.gaia.feature.shell.MoreHubScreen
import com.gaiaframework.gaia.feature.speech.SpeechScreen
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
@Suppress("LongParameterList") // Explicit app-owned services compose independent features without feature imports.
internal fun GaiaApp(
    sessions: SessionManager,
    server: AppServer,
    deepLinks: StateFlow<DeepLinkRequest?>,
    onDeepLinkConsumed: (Long) -> Unit,
    imageMedia: ImageMediaRepository? = null,
    media: MediaRepository? = null,
    settings: SettingsRepository? = null,
) {
    val sessionState by sessions.state.collectAsStateWithLifecycle()
    val deepLink by deepLinks.collectAsStateWithLifecycle()
    val sessionScope = rememberCoroutineScope()
    val fallbackPreferences = remember { MutableStateFlow(AppSettings()) }
    val preferences by (settings?.settings ?: fallbackPreferences).collectAsStateWithLifecycle(initialValue = AppSettings())
    LaunchedEffect(sessionState) {
        if (sessionState.shouldClearPrivateMedia) {
            withContext(NonCancellable) {
                imageMedia?.clearPrivateState()
                media?.clearPrivateState()
            }
        }
    }
    GoogleDownloadSessionScope(sessionId = (sessionState as? AuthSessionState.SignedIn)?.sessionGeneration) {
        GoogleIntegrationSessionScope(sessionGeneration = (sessionState as? AuthSessionState.SignedIn)?.sessionGeneration) {
            CompositionLocalProvider(
                LocalImageMediaRepository provides imageMedia,
                LocalVideoMediaRepository provides media,
                LocalPrivateFeatureScope provides privateFeatureScope(sessionState),
                com.gaiaframework.gaia.core.ui.voice.LocalSubagentAuthorizationScope provides privateFeatureScope(sessionState),
                LocalVoiceSubagentInspector provides { request, dismiss -> NativeVoiceSubagentInspector(request, dismiss, preferences) },
            ) {
                when (sessionState) {
                    AuthSessionState.Restoring -> RestoringSession()
                    is AuthSessionState.SignedIn ->
                        SignedInGaia(deepLink?.forSession(sessionState), onDeepLinkConsumed, server) {
                            sessionScope.launch { runCatching { sessions.logout() } }
                        }
                    else ->
                        SignInGate(
                            sessions,
                            (sessionState as? AuthSessionState.RecoverableError)?.message,
                            server.signInCallback,
                            server.label,
                            server.changeServer.takeIf { server.label != null },
                        )
                }
            }
        }
    }
}

@Composable
private fun RestoringSession() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun SignInGate(
    sessions: SessionManager,
    errorMessage: String?,
    callbackUrl: String,
    serverLabel: String?,
    changeServer: (() -> Unit)?,
) {
    val scope = rememberCoroutineScope()
    var browserError by remember { mutableStateOf<String?>(null) }
    val openSignIn =
        rememberHostedAuthTab(
            callbackUrl,
            onReturn = { callback -> scope.launch { runCatching { sessions.completeAuthorization(callback) } } },
            onDismiss = {},
            onFailure = { browserError = it },
        )

    fun switchServer(openSetup: () -> Unit) {
        scope.launch {
            if (sessions.state.value is AuthSessionState.RecoverableError) {
                // Logout clears the local session even if the previous server is offline.
                runCatching { sessions.logout() }
            } else {
                sessions.cancelPendingAuthorization()
            }
            if (sessions.state.value == AuthSessionState.SignedOut) openSetup()
        }
    }

    SignInScreen(
        server =
            serverLabel?.let { label ->
                SignInServer(label, changeServer?.let { openSetup -> { switchServer(openSetup) } })
            },
        onSignIn = {
            scope.launch {
                runCatching { sessions.beginAuthorization() }.onSuccess { authorize ->
                    browserError = null
                    openSignIn(authorize)
                }
            }
        },
        errorMessage = browserError ?: errorMessage,
    )
}

@Composable
private fun SignedInGaia(
    deepLink: DeepLinkRequest?,
    onDeepLinkConsumed: (Long) -> Unit,
    server: AppServer,
    onSignOut: () -> Unit,
) {
    SessionContent { owner ->
        val companion = hiltViewModel<CompanionViewModel>(viewModelStoreOwner = owner)
        CompanionHost(companion.controller) {
            SignedInShell(deepLink, onDeepLinkConsumed) { route, stack, onDetail ->
                Box(Modifier.fillMaxSize()) {
                    GaiaRouteContent(route, stack, server, onSignOut, onDetail)
                    if (route.canShowInsightAlerts()) {
                        val guard = LocalNavigationGuard.current
                        com.gaiaframework.gaia.insights.InsightAlerts { target ->
                            val destination = nativeActionRoute(target)
                            guard?.navigate(GaiaNavigationRequest.Destination(destination)) ?: stack.navigateTo(destination)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SignedInShell(
    deepLink: DeepLinkRequest?,
    onDeepLinkConsumed: (Long) -> Unit,
    content: @Composable (NavKey, MutableList<NavKey>, (Boolean) -> Unit) -> Unit,
) {
    val initialRoute = deepLink?.takeUnless { isOAuthCallback(it.uri) }?.toRoute() ?: GaiaRoute.Home
    val initialDeepLinkGeneration = remember { deepLink?.generation }
    val backStack = rememberNavBackStack(initialRoute)
    var imageDraft by remember { mutableStateOf<Pair<String, SavedImageReference>?>(null) }
    GaiaNavigationHost(backStack, { image -> imageDraft = UUID.randomUUID().toString() to image }) { navigation ->
        LaunchedEffect(deepLink?.generation) {
            deepLink?.takeUnless { isOAuthCallback(it.uri) }?.let { request ->
                if (shouldApplyDeepLink(initialDeepLinkGeneration, request.generation)) {
                    val route = request.toRoute().withCodeReturn(backStack.lastOrNull())
                    navigation.navigate(GaiaNavigationRequest.Destination(route, replaceRoot = true))
                }
                onDeepLinkConsumed(request.generation)
            }
        }
        val current = backStack.lastOrNull() as? GaiaRoute ?: GaiaRoute.Home
        var conversationDetail by remember(current) { mutableStateOf(current is GaiaRoute.Chat) }
        CompositionLocalProvider(
            LocalOpenSavedMedia provides { id ->
                navigation.navigate(GaiaNavigationRequest.Destination(GaiaRoute.MediaItem(id)))
            },
            LocalGeneratedImageTools provides { GeneratedImageTools(it) },
            LocalImageEditDraft provides { image -> navigation.navigate(GaiaNavigationRequest.ImageDraft(image)) },
            LocalOpenToolSettings provides { navigation.navigate(GaiaNavigationRequest.Destination(GaiaRoute.Settings)) },
        ) {
            AdaptiveShell(
                current = current.topLevelDestination(),
                hideBottomNavigation = conversationDetail || current is GaiaRoute.Code && current.fromChat,
                onDestination = { selected ->
                    navigation.navigate(GaiaNavigationRequest.Destination(selected.route(), replaceRoot = true))
                },
            ) {
                Box(
                    modifier = Modifier.fillMaxSize().destinationInsets(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    NavDisplay(
                        modifier = Modifier.widthIn(max = current.contentWidth()).fillMaxSize(),
                        backStack = backStack,
                        onBack = navigation::back,
                        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                        entryProvider = { route ->
                            NavEntry(route) {
                                DestinationTheme(route) {
                                    content(route, backStack) { detail ->
                                        if (backStack.lastOrNull() == route) conversationDetail = detail
                                    }
                                }
                            }
                        },
                    )
                    ShellCompanion(navigation, Modifier.align(Alignment.BottomEnd), conversationDetail)
                }
            }
            SignedInOverlays(navigation, imageDraft) { imageDraft = null }
        }
    }
}

private fun NavKey.canShowInsightAlerts() =
    when (this) {
        is GaiaRoute.Chat, GaiaRoute.Chats, GaiaRoute.Voice, is GaiaRoute.VoiceCall,
        is GaiaRoute.Insights, is GaiaRoute.Activity, GaiaRoute.Notifications,
        -> false
        else -> true
    }

@Composable
private fun ShellCompanion(
    navigation: com.gaiaframework.gaia.core.ui.NavigationGuard,
    modifier: Modifier,
    conversationDetail: Boolean,
) {
    CompanionOverlay(
        openChat = { id ->
            navigation.navigate(GaiaNavigationRequest.RestoreChat("chat/${Uri.encode(id)}"))
        },
        openVoice = { navigation.navigate(GaiaNavigationRequest.Destination(GaiaRoute.Voice)) },
        modifier = if (conversationDetail) modifier.padding(bottom = 128.dp) else modifier,
    )
}

@Composable
private fun Modifier.destinationInsets(): Modifier =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))

@Composable
internal fun DestinationTheme(
    route: NavKey,
    content: @Composable () -> Unit,
) {
    when (route) {
        GaiaRoute.Media, is GaiaRoute.MediaItem, is GaiaRoute.Workflows, is GaiaRoute.Watchers -> content()
        else -> GaiaPageTheme(content)
    }
}

private fun GaiaRoute.contentWidth() =
    when (this) {
        GaiaRoute.Chats, is GaiaRoute.Chat, GaiaRoute.Media, is GaiaRoute.MediaItem,
        GaiaRoute.Home, GaiaRoute.Create, GaiaRoute.More, GaiaRoute.Devices, GaiaRoute.Settings, GaiaRoute.DeskTools,
        GaiaRoute.Assistants, GaiaRoute.AgentTeams, GaiaRoute.Prompts, is GaiaRoute.Code,
        -> 1600.dp
        GaiaRoute.Voice, is GaiaRoute.VoiceCall, is GaiaRoute.Cameras, is GaiaRoute.Insights -> 1120.dp
        GaiaRoute.Speech, GaiaRoute.Transcription,
        GaiaRoute.Notifications, is GaiaRoute.Integrations, GaiaRoute.Memory, is GaiaRoute.Identity, is GaiaRoute.Account,
        GaiaRoute.ApiKeys, GaiaRoute.Tasks, is GaiaRoute.Activity,
        is GaiaRoute.Watchers, is GaiaRoute.Workflows, GaiaRoute.Projects, GaiaRoute.Computers,
        -> 840.dp
        is GaiaRoute.ComputerDesktop -> 1600.dp
    }

internal fun DeepLinkRequest.forSession(session: AuthSessionState): DeepLinkRequest? =
    takeIf { sessionGeneration == null || sessionGeneration == (session as? AuthSessionState.SignedIn)?.sessionGeneration }

internal fun shouldApplyDeepLink(
    initialGeneration: Long?,
    requestGeneration: Long,
): Boolean = initialGeneration != requestGeneration

@Composable
private fun GaiaRouteContent(
    route: NavKey,
    backStack: MutableList<NavKey>,
    server: AppServer,
    onSignOut: () -> Unit,
    onConversationDetailChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val downloadGoogle = LocalGoogleDownload.current
    val navigation = LocalNavigationGuard.current
    val openRoute: (String) -> Unit = { requested ->
        val destination = nativeActionRoute(requested).markChatHandoff(route)
        navigation?.navigate(GaiaNavigationRequest.Destination(destination)) ?: backStack.navigateTo(destination)
    }
    val openChatLink: (String) -> Unit = { value ->
        val nativeRoute = server.chatRoute(value)
        if (GoogleDownloadLink.id(value) != null || MicrosoftDownloadLink.id(value) != null) {
            downloadGoogle(value)
        } else if (nativeRoute != null) {
            backStack.navigateTo(nativeRoute)
        } else {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value))) }
        }
    }
    val gaiaRoute = route as? GaiaRoute ?: return HomeScreen(openRoute)
    CompositionLocalProvider(LocalNativeSubagentLink provides openChatLink) {
        when (route) {
            GaiaRoute.Home, GaiaRoute.Chats, is GaiaRoute.Chat, GaiaRoute.Voice, is GaiaRoute.VoiceCall ->
                TopLevelRouteContent(gaiaRoute, openRoute, openChatLink, onConversationDetailChanged)
            GaiaRoute.Create, GaiaRoute.Assistants, GaiaRoute.AgentTeams, GaiaRoute.Prompts, GaiaRoute.Speech,
            GaiaRoute.Transcription, GaiaRoute.Media, is GaiaRoute.MediaItem,
            ->
                CreateRouteContent(gaiaRoute, openRoute)
            else -> MoreRouteContent(gaiaRoute, openRoute, server, onSignOut)
        }
    }
}

@Composable
private fun TopLevelRouteContent(
    route: GaiaRoute,
    openRoute: (String) -> Unit,
    openChatLink: (String) -> Unit,
    onConversationDetailChanged: (Boolean) -> Unit,
) {
    val chatNavigation =
        ChatScreenNavigation(
            openChatLink,
            onConversationDetailChanged,
            onOpenDesktop = { openRoute("computer-desktop/$it") },
            onOpenIdentity = { id, project -> openRoute(identityPath(id, project)) },
            deskPrompt = (route as? GaiaRoute.Chat)?.deskPrompt,
            code =
                ChatCodeNavigation(
                    openCode = { id -> openRoute(if (id == null) "code" else "code?session=$id") },
                    manageGithub = { openRoute("code/github") },
                    taskPanel = { origin, id, back ->
                        SessionContent { owner ->
                            LinkedCodeTask(hiltViewModel(viewModelStoreOwner = owner, key = "chat-code:$id"), origin, id, back)
                        }
                    },
                ) { id, binding, caps -> OpenCode(id, binding, true, caps.canPair, caps.webOrigin) },
        )
    when (route) {
        GaiaRoute.Home -> NativeHomeScreen(openRoute)
        GaiaRoute.Chats, is GaiaRoute.Chat ->
            SessionContent { owner ->
                val chat = route as? GaiaRoute.Chat
                ChatsScreen(
                    initialRoute = chat?.initialRoute,
                    initialRouteGeneration = chat?.requestGeneration ?: 0L,
                    navigation = chatNavigation,
                    viewModel = hiltViewModel(viewModelStoreOwner = owner),
                )
            }
        GaiaRoute.Voice, is GaiaRoute.VoiceCall ->
            SessionContent { owner ->
                VoiceScreen(
                    viewModel = hiltViewModel(viewModelStoreOwner = owner),
                    autoStartGeneration = (route as? GaiaRoute.VoiceCall)?.requestGeneration,
                )
            }
        else -> HomeScreen(openRoute)
    }
}

@Composable
private fun CreateRouteContent(
    route: GaiaRoute,
    openRoute: (String) -> Unit,
) {
    when (route) {
        GaiaRoute.Create -> CreateHubScreen(openRoute)
        GaiaRoute.Assistants -> AssistantsScreen(openRoute)
        GaiaRoute.AgentTeams -> SessionContent { owner -> AgentTeamsScreen(hiltViewModel(viewModelStoreOwner = owner)) }
        GaiaRoute.Prompts -> PromptsScreen(openRoute)
        GaiaRoute.Speech -> SpeechScreen()
        GaiaRoute.Transcription -> NativeTranscriptionScreen()
        else ->
            SessionContent { owner ->
                MediaScreen(
                    viewModel = hiltViewModel(viewModelStoreOwner = owner),
                    initialMediaId = (route as? GaiaRoute.MediaItem)?.id,
                    creation = hiltViewModel(viewModelStoreOwner = owner),
                )
            }
    }
}

@Composable
private fun CodeHub(
    route: GaiaRoute,
    openRoute: (String) -> Unit,
    onSignOut: () -> Unit,
) {
    SessionContent { owner ->
        if (route is GaiaRoute.Code) {
            val navigation = LocalNavigationGuard.current
            val back = navigation?.takeIf { route.fromChat }?.let { it::back }
            CodeScreen(hiltViewModel(viewModelStoreOwner = owner), route.sessionId, route.requestGeneration, returnToChat = back) {
                openRoute("code/github")
            }
        } else {
            CodeEntry(hiltViewModel(viewModelStoreOwner = owner)) { available ->
                MoreHubScreen(openRoute, onSignOut, codeEnabled = available)
            }
        }
    }
}

@Composable
private fun MoreRouteContent(
    route: GaiaRoute,
    openRoute: (String) -> Unit,
    server: AppServer,
    onSignOut: () -> Unit,
) {
    when (route) {
        GaiaRoute.More, is GaiaRoute.Code -> CodeHub(route, openRoute, onSignOut)
        GaiaRoute.ApiKeys, is GaiaRoute.Cameras, GaiaRoute.Tasks, is GaiaRoute.Watchers, is GaiaRoute.Workflows, GaiaRoute.Projects,
        GaiaRoute.Computers, is GaiaRoute.ComputerDesktop, is GaiaRoute.Identity, is GaiaRoute.Insights, is GaiaRoute.Activity,
        -> PrivateMoreRouteContent(route, openRoute)
        GaiaRoute.Notifications -> NotificationsScreen(openRoute)
        is GaiaRoute.Integrations ->
            IntegrationsScreen(route.externalReturn, returnToCode = route.codeReturnAction(openRoute))
        GaiaRoute.Devices -> DevicesScreen(openRoute)
        GaiaRoute.Memory ->
            MemoryScreen(
                onOpenIdentity = { openRoute("identity") },
                onOpenSource = { conversation, message ->
                    openRoute("chat/${android.net.Uri.encode(conversation)}?messageId=${android.net.Uri.encode(message)}")
                },
            )

        is GaiaRoute.Account ->
            AccountScreen(
                server.accountCallback,
                server.parseAccountReturn,
                externalReturn = route.externalReturn,
                onOpenApiKeys = { openRoute("api-keys") },
            )
        else ->
            SessionContent { owner ->
                SettingsScreen(
                    viewModel = hiltViewModel(viewModelStoreOwner = owner),
                    onOpenIdentity = { openRoute("identity") },
                    onOpenInsights = { openRoute("insight-settings") },
                    openDeskTools = route == GaiaRoute.DeskTools,
                )
            }
    }
}
