package com.gaiaframework.gaia

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.data.features.NetworkIntegrationFiles
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.ImageMediaRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.NativeExternalFlow
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.core.notifications.CodePushDelivery
import com.gaiaframework.gaia.core.notifications.InsightPushDelivery
import com.gaiaframework.gaia.core.notifications.NotificationDeepLink
import com.gaiaframework.gaia.core.notifications.isActivityLink
import com.gaiaframework.gaia.core.notifications.isCodeAlertLink
import com.gaiaframework.gaia.core.realtime.camera.CameraViewerFactory
import com.gaiaframework.gaia.feature.chats.LocalIntegrationFiles
import com.gaiaframework.gaia.insights.BriefingBanner
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var voiceOffers: com.gaiaframework.gaia.insights.VoiceOffers

    @Inject lateinit var mcp: com.gaiaframework.gaia.core.domain.features.McpRepository

    @Inject lateinit var sessions: SessionManager

    @Inject lateinit var events: com.gaiaframework.gaia.core.realtime.UserEventSocket

    @Inject lateinit var hostedReturns: com.gaiaframework.gaia.core.auth.HostedAccountReturn

    @Inject lateinit var notifications: NotificationRepository

    @Inject lateinit var insightPush: InsightPushDelivery

    @Inject lateinit var codePush: CodePushDelivery

    @Inject lateinit var configuration: EnvironmentConfiguration

    @Inject lateinit var imageMedia: ImageMediaRepository

    @Inject lateinit var integrationFiles: NetworkIntegrationFiles

    @Inject lateinit var media: MediaRepository

    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var cameraViewerFactory: CameraViewerFactory

    private val activityLaunch by lazy { ActivityLaunch(sessions) }
    private val deepLink = MutableStateFlow<DeepLinkRequest?>(null)
    internal val incomingLinks: kotlinx.coroutines.flow.StateFlow<DeepLinkRequest?> get() = deepLink
    private var deepLinkGeneration = 0L

    override fun onUserInteraction() {
        super.onUserInteraction()
        events.userInteracted()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (configuration.confirmedIssuer == null) {
            setContent {
                GaiaTheme {
                    com.gaiaframework.gaia.feature.auth.SignInScreen(
                        onSignIn = { ServerSetupActivity.open(this) },
                        primaryLabel = "Connect to a server",
                    )
                }
            }
            return
        }
        val server = AppServer(configuration, ::parseAccountReturn) { ServerSetupActivity.open(this) }
        voiceOffers.attach(this)
        val initial = intent
        if (initial?.action != Intent.ACTION_SEND) publishExternalLink(initial?.data)
        lifecycleScope.launch {
            sessions.restore()
            if (intent === initial && !initial.isRestoredPrivateLink(savedInstanceState)) handleIntent(initial)
        }
        setContent {
            GaiaTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    CompositionLocalProvider(
                        LocalCameraViewerFactory provides cameraViewerFactory,
                        LocalIntegrationFiles provides integrationFiles,
                        LocalActivityLaunch provides activityLaunch,
                    ) {
                        GaiaApp(
                            sessions = sessions,
                            server = server,
                            deepLinks = incomingLinks,
                            onDeepLinkConsumed = ::consumeDeepLink,
                            imageMedia = imageMedia,
                            media = media,
                            settings = settings,
                        )
                        BriefingBanner(voiceOffers.prompts)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action != Intent.ACTION_SEND) publishExternalLink(intent.data)
        lifecycleScope.launch {
            val privateInput = intent.action == Intent.ACTION_SEND || intent.data?.let(::privateLink) == true
            if (privateInput && sessions.state.value == AuthSessionState.Restoring) {
                sessions.restore()
            }
            if (this@MainActivity.intent === intent) handleIntent(intent)
        }
    }

    private suspend fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) return receiveActivityShare(intent)
        val callback = intent?.data ?: return
        if (callback.matchesConfiguredCallback(configuration.oauthCallbackUrl)) {
            runCatching { sessions.completeAuthorization(callback.toString()) }
            return
        }
        if (privateLink(callback)) {
            handlePrivateLink(intent, callback)
            return
        }
        val notificationId = callback.notificationReadId()
        if (notificationId != null && sessions.state.value is AuthSessionState.SignedIn) {
            runCatching { notifications.setRead(notificationId, true) }
        }
    }

    private suspend fun handlePrivateLink(
        source: Intent,
        callback: Uri,
    ) {
        when {
            isCodeAlertLink(callback) -> handleCodeLink(source, callback)
            isActivityLink(callback) -> handleActivityLink(source, callback)
            else -> handleInsightLink(source, callback)
        }
    }

    private fun receiveActivityShare(source: Intent) {
        val current = sessions.state.value as? AuthSessionState.SignedIn ?: return
        if (!source.hasExtra(Intent.EXTRA_TEXT)) return
        val input = source.sharedActivityInput()
        source.removeExtra(Intent.EXTRA_TEXT)
        if (input == null) {
            Toast.makeText(this, "Share a GitHub pull request or release link to Activity.", Toast.LENGTH_LONG).show()
            return
        }
        val generation = activityLaunch.stage(input) ?: return
        deepLink.value = DeepLinkRequest(generation, "gaia://activity".toUri(), sessionGeneration = current.sessionGeneration)
    }

    private fun publishExternalLink(uri: Uri?) {
        // Defer private notification links until the initiating session has been restored.
        publishDeepLink(uri?.takeUnless(::privateLink))
    }

    private suspend fun handleCodeLink(
        source: Intent,
        callback: Uri,
    ) {
        val owner = sessions.state.value as? AuthSessionState.SignedIn ?: return
        val target = runCatching { codePush.currentTarget(source, owner) }.getOrNull() ?: return
        if (intent === source && sessions.state.value.sameOwner(owner)) {
            publishDeepLink(callback, owner.sessionGeneration, target.sessionId)
            runCatching { notifications.setRead(target.id, true) }
        }
    }

    private suspend fun handleActivityLink(
        source: Intent,
        callback: Uri,
    ) {
        val owner = sessions.state.value as? AuthSessionState.SignedIn ?: return
        val target = NotificationDeepLink.activityPath(callback, configuration.webBaseUrl) ?: return
        val id = callback.notificationReadId()
        if (callback.getQueryParameters("notificationId").isNotEmpty()) {
            if (id == null) return
            val current = runCatching { insightPush.isCurrentTap(source, owner, id, target) }.getOrDefault(false)
            if (!current) return
        }
        if (intent === source && sessions.state.value.sameOwner(owner)) {
            publishDeepLink(callback, owner.sessionGeneration)
            if (id != null) runCatching { notifications.setRead(id, true) }
        }
    }

    private suspend fun handleInsightLink(
        source: Intent,
        callback: Uri,
    ) {
        val owner = sessions.state.value as? AuthSessionState.SignedIn ?: return
        val target = deepLinkRoute(callback, configuration.webBaseUrl)
        if (target != "insights" && !target.startsWith("insights/")) return
        if (callback.isWebInsight()) {
            publishDeepLink(callback, owner.sessionGeneration)
            return
        }
        val id = callback.notificationReadId() ?: return
        val matches = runCatching { insightPush.isCurrentTap(source, owner, id, target) }.getOrDefault(false)
        if (matches && intent === source && sessions.state.value.sameOwner(owner)) {
            publishDeepLink(callback, owner.sessionGeneration)
            runCatching { notifications.setRead(id, true) }
        }
    }

    private fun publishDeepLink(
        uri: Uri?,
        sessionGeneration: Long? = null,
        codeSession: String? = null,
    ) {
        if (uri != null &&
            uri.matchesConfiguredCallback(configuration.integrationCallbackUrl) &&
            uri.getQueryParameter("state")?.startsWith("mcp-") == true
        ) {
            mcp.acceptCallback(uri.toString())
            intent?.data = null
            return
        }
        deepLink.value =
            uri?.takeUnless { it.matchesConfiguredCallback(configuration.oauthCallbackUrl) }?.let {
                val generation = ++deepLinkGeneration
                DeepLinkRequest(
                    generation = generation,
                    uri = it,
                    codeSession = codeSession,
                    sessionGeneration = sessionGeneration,
                    webOrigin = configuration.webBaseUrl,
                    nativeReturn = NativeCallbackParser(configuration, hostedReturns::consume).parse(it.toString(), generation),
                )
            }
    }

    private fun parseAccountReturn(value: String): NativeExternalReturn? =
        NativeCallbackParser(configuration, hostedReturns::consume)
            .parse(value, ++deepLinkGeneration)
            ?.takeIf { it.flow == NativeExternalFlow.ACCOUNT_ACCESS }

    internal fun consumeDeepLink(generation: Long) {
        deepLink.update { request -> request?.takeUnless { it.generation == generation } }
    }

    private fun Uri.matchesConfiguredCallback(value: String): Boolean {
        val expected = Uri.parse(value)
        return scheme == "https" &&
            scheme == expected.scheme &&
            host == expected.host &&
            port == -1 &&
            userInfo == null &&
            path == expected.path &&
            fragment == null
    }
}

data class DeepLinkRequest(
    val generation: Long,
    val uri: Uri,
    val nativeReturn: NativeExternalReturn? = null,
    val webOrigin: String? = null,
    val sessionGeneration: Long? = null,
    val codeSession: String? = null,
)

private fun privateLink(uri: Uri): Boolean = NotificationDeepLink.isInsightLink(uri) || isActivityLink(uri) || isCodeAlertLink(uri)

private fun Intent?.isRestoredPrivateLink(saved: Bundle?): Boolean =
    this != null &&
        (saved != null || flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) &&
        data?.let(::privateLink) == true

private fun AuthSessionState.sameOwner(owner: AuthSessionState.SignedIn) =
    this is AuthSessionState.SignedIn &&
        sessionGeneration == owner.sessionGeneration &&
        authorizationSessionId == owner.authorizationSessionId

private fun Uri.isWebInsight() = scheme == "https" && getQueryParameters("notificationId").isEmpty()

private fun Uri.notificationReadId(): String? {
    if (!isHierarchical) return null
    if (NotificationDeepLink.isInsightLink(this) && !isValidInsightTap()) return null
    val links = NotificationDeepLink
    if (isWorkflowLink() && (scheme != "gaia" || links.workflowExecutionId(this) == null)) return null
    return getQueryParameters("notificationId").singleOrNull()?.takeIf { it.matches(Regex("[A-Za-z0-9._:-]{1,160}")) }
}

private fun Uri.isValidInsightTap(): Boolean =
    scheme == "gaia" && (NotificationDeepLink.insightId(this) != null || NotificationDeepLink.isInsightInbox(this, null))
