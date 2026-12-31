package com.gaiaframework.gaia

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.data.features.NetworkNotificationRepository
import com.gaiaframework.gaia.core.data.features.activity.NetworkActivityRepository
import com.gaiaframework.gaia.core.data.features.insights.NetworkInsightRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.auth.SecureSessionStore
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.StoredPendingAuthorization
import com.gaiaframework.gaia.core.model.StoredRefreshCredential
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.network.ActivityApi
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.core.network.NotificationApi
import com.gaiaframework.gaia.core.network.auth.AccessTokenInterceptor
import com.gaiaframework.gaia.core.network.auth.NetworkOAuthGateway
import com.gaiaframework.gaia.core.network.auth.OAuthApi
import com.gaiaframework.gaia.core.network.di.InsightApiProvider
import com.gaiaframework.gaia.core.notifications.InsightPushDelivery
import com.gaiaframework.gaia.feature.code.CodeScreen
import com.gaiaframework.gaia.feature.code.CodeViewModel
import com.gaiaframework.gaia.feature.insights.InsightDestination
import com.gaiaframework.gaia.feature.insights.InsightsScreen
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.atomic.AtomicInteger

/** Exercise real activity delivery and session restoration, replacing only the server and the surrounding app shell. */
internal class InsightNotificationFixture(
    app: Application,
    server: MockWebServer,
) : Application.ActivityLifecycleCallbacks {
    val configuration =
        AppConfigurationModule.environmentConfiguration(app).copy(
            apiBaseUrl = "http://127.0.0.1:${server.port}/api/v1/",
            confirmedIssuer = "https://test.invalid",
            serverGeneration = "original-profile",
        )
    private val api =
        Retrofit
            .Builder()
            .baseUrl(configuration.apiBaseUrl)
            .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
            .build()
    private val notifications = NetworkNotificationRepository(api.create(NotificationApi::class.java))
    private val insights = NetworkInsightRepository(api.create(InsightApi::class.java))
    val routes = AtomicInteger()
    val reads = AtomicInteger()
    val resumed = AtomicInteger()
    val fixture = InsightFixture(pushEnabled = true)
    val assignments = AssignmentNotificationFixture()
    val code = CodeNotificationFixture(notifications)

    @Volatile var main: MainActivity? = null

    @Volatile var session: String? = "original-session"

    @Volatile var profile = configuration

    init {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when {
                        request.path?.endsWith("/oauth/token") == true ->
                            MockResponse().setBody(
                                """{"access_token":"dummy","refresh_token":"dummy","token_type":"Bearer","expires_in":3600,
                              "session":{"id":"$session","expiresAt":"2099-01-01T00:00:00Z"}}""",
                            )
                        request.path == "/api/v1/notifications/pi-test-notice/read" -> {
                            reads.incrementAndGet()
                            MockResponse().setResponseCode(204)
                        }
                        else -> code.response(request, reads) ?: assignments.response(request, reads) ?: fixture.dispatch(request)
                    }
            }
    }

    fun delivery() =
        InsightPushDelivery(notifications, { insights }, configuration) {
            NetworkActivityRepository(api.create(ActivityApi::class.java))
        }

    override fun onActivityCreated(
        activity: Activity,
        savedInstanceState: Bundle?,
    ) {
        if (activity !is MainActivity) return
        activity.configuration = profile
        val sessions = SessionManager(profile, NetworkOAuthGateway(api.create(OAuthApi::class.java)), LocalSession(session != null))
        activity.sessions = sessions
        activity.notifications = notifications
        activity.codePush = code.delivery(profile)
        // Use the same client generation guard as production, before onCreate restores the session.
        val client = OkHttpClient.Builder().addInterceptor(AccessTokenInterceptor(sessions)).build()
        activity.insightPush =
            InsightPushDelivery(
                notifications,
                { NetworkInsightRepository(InsightApiProvider.insightApi(api, client, sessions)) },
                profile,
                { NetworkActivityRepository(InsightApiProvider.activityApi(api, client, sessions)) },
            )
    }

    override fun onActivityStarted(activity: Activity) {
        if (activity !is MainActivity || activity === main) return
        main = activity
        if (session == null) return // Keep the production sign-in gate for signed-out taps.
        activity.setContent {
            GaiaTheme {
                val auth by activity.sessions.state.collectAsState()
                val link by activity.incomingLinks.collectAsState()
                if (auth is AuthSessionState.SignedIn) {
                    SignedInShell(link?.forSession(auth), {
                        routes.incrementAndGet()
                        activity.consumeDeepLink(it)
                    }) { route, _, _ ->
                        if (route is GaiaRoute.Insights) {
                            val model = remember(route) { insightModel(configuration.apiBaseUrl) }
                            InsightsScreen(model, InsightDestination(InsightScope(), route.id, false)) { _, _ -> }
                        } else if (route is GaiaRoute.Code) {
                            val model = remember(route) { CodeViewModel(code.client) }
                            CodeScreen(model, route.sessionId, route.requestGeneration)
                        } else {
                            Text(if (route is GaiaRoute.Activity) "Assignment ${route.id}" else "Fixture home")
                        }
                    }
                }
            }
        }
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity is MainActivity) resumed.incrementAndGet()
    }

    override fun onActivityDestroyed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(
        activity: Activity,
        outState: Bundle,
    ) = Unit
}

private class LocalSession(
    signedIn: Boolean,
) : SecureSessionStore {
    private var credential = if (signedIn) StoredRefreshCredential("dummy", Long.MAX_VALUE) else null

    override suspend fun readRefreshCredential() = credential

    override suspend fun writeRefreshCredential(credential: StoredRefreshCredential) {
        this.credential = credential
    }

    override suspend fun clearRefreshCredential() {
        credential = null
    }

    override suspend fun readPendingAuthorization(): StoredPendingAuthorization? = null

    override suspend fun writePendingAuthorization(authorization: StoredPendingAuthorization) = Unit

    override suspend fun clearPendingAuthorization() = Unit
}
