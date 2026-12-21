package com.gaiaframework.gaia.core.network.auth

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.auth.OAuthFailure
import com.gaiaframework.gaia.core.domain.auth.OAuthGateway
import com.gaiaframework.gaia.core.domain.auth.SecureSessionStore
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.OAuthTokenSet
import com.gaiaframework.gaia.core.model.StoredRefreshCredential
import com.gaiaframework.gaia.core.network.di.DeskNetworkModule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class SessionHttpBoundaryTest {
    @Test
    fun `proactive temporary refresh failure reaches async caller and retains signed in session for recovery`() {
        MockWebServer().use { server ->
            val gateway = mockk<OAuthGateway>()
            val store = credentialStore()
            coEvery { gateway.refresh(any(), any()) } returns tokens(lifetimeSeconds = 30)
            val sessions = SessionManager(CONFIGURATION, gateway, store)
            runBlocking { sessions.restore() }
            val originalState = sessions.state.value
            val unavailable = OAuthFailure.Temporary(IOException("unexpected end of stream"))
            coEvery { gateway.refresh(any(), any()) } throws unavailable
            val client = client(sessions)

            val failure = asyncFailure(client, server)

            assertSame(unavailable, failure.cause)
            assertSame(originalState, sessions.state.value)
            assertEquals(0, server.requestCount)
            assertCredentialRetained(store)

            coEvery { gateway.refresh(any(), any()) } returns tokens()
            server.enqueue(MockResponse().setBody("recovered"))
            client.newCall(Request.Builder().url(server.url("/integrations")).build()).execute().use { response ->
                assertEquals(200, response.code)
            }
            assertEquals("Bearer access-fixture", server.takeRequest().getHeader("Authorization"))
            assertTrue(sessions.state.value is AuthSessionState.SignedIn)
            assertCredentialRetained(store)
        }
    }

    @Test
    fun `unauthorized refresh failure reaches async caller without replay or clearing credentials`() {
        MockWebServer().use { server ->
            val gateway = mockk<OAuthGateway>()
            val store = credentialStore()
            coEvery { gateway.refresh(any(), any()) } returns tokens()
            val sessions = SessionManager(CONFIGURATION, gateway, store)
            runBlocking { sessions.restore() }
            val originalState = sessions.state.value
            val unavailable = OAuthFailure.Temporary(IOException("network unavailable"))
            coEvery { gateway.refresh(any(), any()) } throws unavailable
            server.enqueue(MockResponse().setResponseCode(401))

            val failure = asyncFailure(client(sessions), server)

            assertSame(unavailable, failure.cause)
            assertSame(originalState, sessions.state.value)
            assertEquals(1, server.requestCount)
            assertCredentialRetained(store)
        }
    }

    @Test
    fun `cancelled proactive refresh reports interrupted IO failure without dispatching request`() {
        MockWebServer().use { server ->
            val sessions = mockk<SessionManager>()
            val cancellation = CancellationException("cancelled")
            coEvery { sessions.accessToken() } throws cancellation

            val failure = asyncFailure(client(sessions), server)

            assertTrue(failure is InterruptedIOException)
            assertSame(cancellation, failure.cause)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `cancelled unauthorized refresh reports interrupted IO failure without replay`() {
        MockWebServer().use { server ->
            val sessions = mockk<SessionManager>()
            val cancellation = CancellationException("cancelled")
            coEvery { sessions.accessToken() } returns "access-fixture"
            coEvery { sessions.refreshAfterUnauthorized(any()) } throws cancellation
            server.enqueue(MockResponse().setResponseCode(401))

            val failure = asyncFailure(client(sessions), server)

            assertTrue(failure is InterruptedIOException)
            assertSame(cancellation, failure.cause)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `protocol refresh failure is an IO failure at the HTTP boundary`() {
        val protocol = OAuthFailure.Protocol("Invalid authorization-session expiry.")

        val failure = runCatching { blockingSessionRequest<Unit> { throw protocol } }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertSame(protocol, failure?.cause)
    }

    @Test
    fun `existing IO failure is preserved without wrapping`() {
        val network = IOException("network unavailable")

        val failure = runCatching { blockingSessionRequest<Unit> { throw network } }.exceptionOrNull()

        assertSame(network, failure)
    }

    @Test
    fun deskRequestsRemainBoundToTheSignInThatOpenedTheReview() =
        runBlocking {
            MockWebServer().use { server ->
                val sessions = mockk<SessionManager>()
                val state = kotlinx.coroutines.flow.MutableStateFlow<AuthSessionState>(AuthSessionState.SignedIn(100, 1))
                io.mockk.every { sessions.state } returns state
                coEvery { sessions.accessToken() } returns "replacement-fixture"
                val config = CONFIGURATION.copy(apiBaseUrl = server.url("/api/v1/").toString())
                val client = client(sessions)
                val previous = DeskNetworkModule.sessionDesk(config, client, sessions)
                state.value = AuthSessionState.SignedIn(200, 2)
                server.enqueue(MockResponse().setBody("""{"items":[],"contacts":[]}"""))
                assertTrue(runCatching { previous.home() }.exceptionOrNull() is IOException)
                coVerify(exactly = 0) { sessions.accessToken() }
                assertEquals(0, server.requestCount)
                val current = DeskNetworkModule.sessionDesk(config, client, sessions)
                assertTrue(current.home().items.isEmpty())
                assertEquals(1, server.requestCount)
            }
        }

    @Test
    fun `a closed origin cannot refresh a request under a replacement session`() {
        val sessions = mockk<SessionManager>()
        val state = kotlinx.coroutines.flow.MutableStateFlow<AuthSessionState>(AuthSessionState.SignedIn(100, 2))
        io.mockk.every { sessions.state } returns state
        val request =
            Request
                .Builder()
                .url("https://example.test/projects")
                .tag(RequestSession::class.java, RequestSession(1))
                .build()
        val response =
            Response
                .Builder()
                .request(request)
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(401)
                .message("Unauthorized")
                .build()

        org.junit.Assert.assertThrows(IOException::class.java) { SessionAuthenticator(sessions).authenticate(null, response) }
        coVerify(exactly = 0) { sessions.refreshAfterUnauthorized(any()) }
    }

    private fun client(sessions: SessionManager): OkHttpClient =
        OkHttpClient
            .Builder()
            .addInterceptor(AccessTokenInterceptor(sessions))
            .authenticator(SessionAuthenticator(sessions))
            .build()

    private fun asyncFailure(
        client: OkHttpClient,
        server: MockWebServer,
    ): IOException {
        val result = CompletableFuture<IOException>()
        client.newCall(Request.Builder().url(server.url("/integrations")).build()).enqueue(
            object : Callback {
                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) {
                    result.complete(e)
                }

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) {
                    response.close()
                    result.completeExceptionally(AssertionError("Expected request failure."))
                }
            },
        )
        return result.get(5, TimeUnit.SECONDS)
    }

    private fun credentialStore(): SecureSessionStore =
        mockk<SecureSessionStore>(relaxUnitFun = true).also { store ->
            coEvery { store.readRefreshCredential() } returns StoredRefreshCredential("refresh-fixture", Instant.now().epochSecond + 3600)
            coEvery { store.readPendingAuthorization() } returns null
        }

    private fun assertCredentialRetained(store: SecureSessionStore) {
        coVerify(exactly = 0) { store.clearRefreshCredential() }
        assertEquals("refresh-fixture", runBlocking { store.readRefreshCredential() }?.refreshToken)
    }

    private fun tokens(lifetimeSeconds: Long = 3600): OAuthTokenSet =
        OAuthTokenSet(
            "access-fixture",
            "refresh-fixture",
            Instant.now().epochSecond + lifetimeSeconds,
            Instant.now().epochSecond + 3600,
            "session-fixture",
            "email",
            "openid",
            "Bearer",
        )

    private companion object {
        val CONFIGURATION =
            EnvironmentConfiguration(
                "test",
                "https://api.example.test/api/v1/",
                "https://chat.example.test/",
                "gaia-android",
                "https://chat.example.test/oauth/native/android/callback",
                "https://chat.example.test/account-access/native/android/callback",
                "https://chat.example.test/integrations/native/android/callback",
            )
    }
}
