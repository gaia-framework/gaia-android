package com.gaiaframework.gaia

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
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
import com.gaiaframework.gaia.core.notifications.NotificationDeepLink
import com.gaiaframework.gaia.core.realtime.camera.CameraViewerFactory
import com.gaiaframework.gaia.feature.chats.LocalIntegrationFiles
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

    @Inject lateinit var hostedReturns: com.gaiaframework.gaia.core.auth.HostedAccountReturn

    @Inject lateinit var notifications: NotificationRepository

    @Inject lateinit var configuration: EnvironmentConfiguration

    @Inject lateinit var imageMedia: ImageMediaRepository

    @Inject lateinit var integrationFiles: NetworkIntegrationFiles

    @Inject lateinit var media: MediaRepository

    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var cameraViewerFactory: CameraViewerFactory

    private val deepLink = MutableStateFlow<DeepLinkRequest?>(null)
    internal val incomingLinks: kotlinx.coroutines.flow.StateFlow<DeepLinkRequest?> get() = deepLink
    private var deepLinkGeneration = 0L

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
        publishExternalLink(intent?.data)
        lifecycleScope.launch {
            sessions.restore()
            handleIntent(intent)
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
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        publishExternalLink(intent.data)
        lifecycleScope.launch { handleIntent(intent) }
    }

    private suspend fun handleIntent(intent: Intent?) {
        val callback = intent?.data ?: return
        if (callback.matchesConfiguredCallback(configuration.oauthCallbackUrl)) {
            runCatching { sessions.completeAuthorization(callback.toString()) }
            return
        }
        if (NotificationDeepLink.isInsightLink(callback)) {
            handleInsightLink(callback)
            return
        }
        val notificationId = callback.notificationReadId() ?: return
        if (sessions.state.value is AuthSessionState.SignedIn) runCatching { notifications.setRead(notificationId, true) }
    }

    private fun publishExternalLink(uri: Uri?) {
        // Defer private notification links until the initiating session has been restored.
        publishDeepLink(uri?.takeUnless(NotificationDeepLink::isInsightLink))
    }

    private suspend fun handleInsightLink(callback: Uri) {
        val owner = sessions.state.value as? AuthSessionState.SignedIn ?: return
        val target = deepLinkRoute(callback, configuration.webBaseUrl)
        val id = callback.notificationReadId()
        if (id == null) {
            publishDeepLink(callback)
            return
        }
        val matches =
            runCatching {
                notifications.notifications().any { it.id == id && it.href == target && !it.archived }
            }.getOrDefault(false)
        if (intent?.data != callback || sessions.state.value != owner) return
        if (matches) {
            publishDeepLink(callback)
            runCatching { notifications.setRead(id, true) }
        } else {
            publishDeepLink(Uri.parse("gaia://notifications"))
        }
    }

    private fun publishDeepLink(uri: Uri?) {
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
)

private fun Uri.notificationReadId(): String? {
    if (!isHierarchical) return null
    if (NotificationDeepLink.isInsightLink(this) && !isValidInsightTap()) return null
    val links = NotificationDeepLink
    if (isWorkflowLink() && (scheme != "gaia" || links.workflowExecutionId(this) == null)) return null
    return getQueryParameters("notificationId").singleOrNull()?.takeIf { it.matches(Regex("[A-Za-z0-9._:-]{1,160}")) }
}

private fun Uri.isValidInsightTap(): Boolean =
    scheme == "gaia" && (NotificationDeepLink.insightId(this) != null || NotificationDeepLink.isInsightInbox(this, null))
