package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.features.UserEventCursorStore
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.UserEventCursor
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.core.network.auth.WebSocketRenewalApi
import com.gaiaframework.gaia.core.realtime.SocketAuthorizationFactory
import com.gaiaframework.gaia.core.realtime.UserEventSocket
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.Instant

/** In-memory credentials only. The repository, socket, protocol and transport are the app's implementations. */
internal class InsightOwnerSession(
    private val endpoint: String,
    private val bearer: String,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http =
        OkHttpClient
            .Builder()
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .addInterceptor { chain ->
                val request =
                    chain
                        .request()
                        .newBuilder()
                        .header("Authorization", "Bearer $bearer")
                        .build()
                chain.proceed(request)
            }.build()
    private val api =
        Retrofit
            .Builder()
            .baseUrl("$endpoint/")
            .client(http)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    val repository = NetworkInsightRepository(api.create(InsightApi::class.java))
    val discussion = NetworkInsightDiscussion(api.create(GaiaApi::class.java), repository, { "openai/gpt-5.4-mini" }, { 1L }) { true }

    suspend fun awaitLiveReview(acknowledge: suspend () -> Unit) {
        val owner = AuthSessionState.SignedIn(Instant.now().epochSecond + 300, 1, "observer")
        val observerState = MutableStateFlow<AuthSessionState>(owner)
        val session =
            mockk<SessionManager> {
                every { state } returns observerState
                coEvery { accessToken(any()) } returns bearer
            }
        val config = EnvironmentConfiguration("local", endpoint, "", "", "", "", "")
        val auth = SocketAuthorizationFactory(session, api.create(WebSocketRenewalApi::class.java), json)
        val cursors = ReviewCursors()
        val socket = UserEventSocket(config, session, cursors, json, auth, http)
        try {
            socket.start()
            withTimeout(15_000) { cursors.subscribed.await() }
            withTimeout(15_000) {
                val hint =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        socket.events.first {
                            it.family == "insight" && !it.replayed && it.payload["reason"] == JsonPrimitive("review")
                        }
                    }
                acknowledge()
                val received = hint.await()
                assertEquals("insight.changed", received.type)
                assertEquals(setOf("reason"), received.payload.keys)
                assertTrue(received.sequence > 0)
            }
        } finally {
            observerState.value = AuthSessionState.SignedOut
            withTimeout(5_000) { socket.connected.first { !it } }
        }
    }
}

private class ReviewCursors : UserEventCursorStore {
    val subscribed = CompletableDeferred<Unit>()
    private var value = UserEventCursor()

    override suspend fun read(): UserEventCursor = value

    override suspend fun update(cursor: UserEventCursor) {
        value = cursor
        subscribed.complete(Unit)
    }
}
