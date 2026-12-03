package com.gaiaframework.gaia

import androidx.test.core.app.ActivityScenario
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.auth.AccessTokenInterceptor
import com.gaiaframework.gaia.core.network.auth.SessionAuthenticator
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/** Explicitly opted-in development checks reuse normal authentication, never export credentials. */
internal class SignedInDevelopmentFixture : AutoCloseable {
    private val activity = ActivityScenario.launch(MainActivity::class.java)
    lateinit var sessions: SessionManager
        private set
    lateinit var configuration: EnvironmentConfiguration
        private set
    val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    val client: OkHttpClient
    val retrofit: Retrofit

    init {
        activity.onActivity {
            sessions = it.sessions
            configuration = it.configuration
        }
        require(configuration.name == "development") { "Live parity checks are development-only." }
        client =
            OkHttpClient
                .Builder()
                .retryOnConnectionFailure(false)
                .addInterceptor(AccessTokenInterceptor(sessions))
                .authenticator(SessionAuthenticator(sessions))
                .readTimeout(90, TimeUnit.SECONDS)
                .build()
        retrofit =
            Retrofit
                .Builder()
                .baseUrl(configuration.apiBaseUrl)
                .client(client)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
    }

    suspend fun awaitSignIn() {
        withTimeout(30_000) {
            while (sessions.state.value is AuthSessionState.Restoring) delay(100)
        }
        assertTrue("Sign in to the development app before this opt-in check.", sessions.state.value is AuthSessionState.SignedIn)
    }

    override fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        activity.close()
    }
}
