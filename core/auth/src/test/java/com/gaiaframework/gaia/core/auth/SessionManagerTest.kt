package com.gaiaframework.gaia.core.auth

import com.gaiaframework.gaia.core.domain.auth.OAuthFailure
import com.gaiaframework.gaia.core.domain.auth.OAuthGateway
import com.gaiaframework.gaia.core.domain.auth.SecureSessionStore
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.OAuthTokenSet
import com.gaiaframework.gaia.core.model.StoredPendingAuthorization
import com.gaiaframework.gaia.core.model.StoredRefreshCredential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionManagerTest {
    @Test
    fun `account removal cleanup cannot sign out a replacement session`() =
        runTest {
            val store = FakeStore(validCredential())
            val manager = SessionManager(CONFIGURATION, FakeGateway { validTokens() }, store)
            manager.restore()
            val first = manager.state.value as AuthSessionState.SignedIn
            manager.beginAuthorization()
            val pending = requireNotNull(store.pendingAuthorization)
            manager.completeAuthorization("${CONFIGURATION.oauthCallbackUrl}?code=authorization-code&state=${pending.state}")
            val replacement = manager.state.value as AuthSessionState.SignedIn
            manager.cancelAuthorization(expectedSessionGeneration = first.sessionGeneration)
            assertEquals(replacement, manager.state.value)
            manager.cancelAuthorization(expectedSessionGeneration = replacement.sessionGeneration)
            assertEquals(AuthSessionState.SignedOut, manager.state.value)
            assertNull(store.readRefreshCredential())
        }

    @Test
    fun `authentication session identity survives refresh and changes after new authorization`() =
        runTest {
            val store = FakeStore(validCredential())
            val manager = SessionManager(CONFIGURATION, FakeGateway { validTokens() }, store)
            manager.restore()
            val first = manager.state.value as AuthSessionState.SignedIn
            manager.refreshAfterUnauthorized("access-2")
            val refreshed = manager.state.value as AuthSessionState.SignedIn
            assertEquals(first.sessionGeneration, refreshed.sessionGeneration)
            assertTrue(refreshed.generation > first.generation)
            manager.beginAuthorization()
            val pending = requireNotNull(store.pendingAuthorization)
            manager.completeAuthorization("${CONFIGURATION.oauthCallbackUrl}?code=authorization-code&state=${pending.state}")
            val replacement = manager.state.value as AuthSessionState.SignedIn
            assertTrue(replacement.sessionGeneration > first.sessionGeneration)
        }

    @Test
    fun `hosted return survives token rotation and expires with its login session`() = runTest {
        val configuration = CONFIGURATION.copy(confirmedIssuer = "https://api.gaiaframework.com")
        val store = FakeStore(validCredential())
        val manager = SessionManager(configuration, FakeGateway { validTokens() }, store)
        manager.restore()
        val returns = HostedAccountReturn(configuration, manager)
        fun begin() = returns.begin("google", configuration.accountAccessCallbackUrl)
        fun state(attempt: HostedAccountReturn.Attempt) = attempt.redirectUrl.substringAfter("client_state=").substringBefore("&")
        val first = begin()
        val second = begin()
        manager.refreshAfterUnauthorized("access-2")
        assertTrue(returns.consume("google", state(first)) == null)
        assertEquals(second.id, returns.consume("google", state(second)))
        assertTrue(returns.consume("google", state(second)) == null)
        val previous = state(begin())
        manager.logout()
        assertTrue(returns.consume("google", previous) == null)
        store.credential = validCredential()
        manager.restore()
        assertTrue(returns.consume("google", previous) == null)
    }

    @Test
    fun `concurrent access token requests share one refresh`() =
        runTest {
            val store = FakeStore(validCredential())
            val gateway =
                FakeGateway {
                    delay(100)
                    validTokens()
                }
            val manager = SessionManager(CONFIGURATION, gateway, store)

            val tokens = List(8) { async { manager.accessToken() } }.awaitAll()

            assertEquals(List(8) { "access-2" }, tokens)
            assertEquals(1, gateway.refreshCalls)
            assertEquals("refresh-2", store.credential?.refreshToken)
            assertTrue(manager.state.value is AuthSessionState.SignedIn)
        }

    @Test
    fun `temporary restore failure retains refresh credential`() =
        runTest {
            val original = validCredential()
            val store = FakeStore(original)
            val manager = SessionManager(CONFIGURATION, FakeGateway { throw OAuthFailure.Temporary() }, store)

            manager.restore()

            assertEquals(original, store.credential)
            assertEquals(0, store.clearCalls)
            assertTrue(manager.state.value is AuthSessionState.RecoverableError)
        }

    @Test
    fun `cancelled restore does not report an authentication error`() =
        runTest {
            val original = validCredential()
            val store = FakeStore(original)
            val manager = SessionManager(CONFIGURATION, FakeGateway { throw CancellationException() }, store)

            val failure = runCatching { manager.restore() }.exceptionOrNull()

            assertTrue(failure is CancellationException)
            assertEquals(original, store.credential)
            assertEquals(0, store.clearCalls)
            assertEquals(AuthSessionState.Restoring, manager.state.value)
        }

    @Test
    fun `concurrent unauthorized responses share one refresh`() =
        runTest {
            val store = FakeStore(validCredential())
            val gateway =
                FakeGateway {
                    delay(100)
                    validTokens()
                }
            val manager = SessionManager(CONFIGURATION, gateway, store)

            val tokens = List(8) { async { manager.refreshAfterUnauthorized("access-1") } }.awaitAll()

            assertEquals(List(8) { "access-2" }, tokens)
            assertEquals(1, gateway.refreshCalls)
        }

    @Test
    fun `invalid grant clears refresh credential`() =
        runTest {
            val store = FakeStore(validCredential())
            val manager = SessionManager(CONFIGURATION, FakeGateway { throw OAuthFailure.InvalidGrant() }, store)

            manager.restore()

            assertNull(store.credential)
            assertEquals(1, store.clearCalls)
            assertEquals(AuthSessionState.SignedOut, manager.state.value)
        }

    @Test
    fun `authorization survives process death and callback is consumed once`() =
        runTest {
            val store = FakeStore(null)
            val firstGateway = FakeGateway { validTokens() }
            val firstProcess = SessionManager(CONFIGURATION, firstGateway, store)

            val authorizeUrl = firstProcess.beginAuthorization()
            val pending = requireNotNull(store.pendingAuthorization)
            store.pendingAuthorization = pending.copy(generation = 7)

            assertTrue(authorizeUrl.startsWith("https://chat.gaiaframework.com/login?"))

            val secondGateway = FakeGateway { validTokens() }
            val restoredProcess = SessionManager(CONFIGURATION, secondGateway, store)
            restoredProcess.restore()
            val callback = "${CONFIGURATION.oauthCallbackUrl}?code=authorization-code&state=${pending.state}"
            restoredProcess.completeAuthorization(callback)

            assertNull(store.pendingAuthorization)
            assertEquals(1, secondGateway.exchangeCalls)
            assertTrue(restoredProcess.state.value is AuthSessionState.SignedIn)

            val replay = runCatching { restoredProcess.completeAuthorization(callback) }.exceptionOrNull()

            assertTrue(replay is OAuthFailure.Protocol)
        }

    @Test
    fun `a restored pending authorization relaunches the same hosted flow`() =
        runTest {
            val store = FakeStore(null)
            val firstProcess = SessionManager(CONFIGURATION, FakeGateway { validTokens() }, store)
            val firstUrl = firstProcess.beginAuthorization()
            val pending = requireNotNull(store.pendingAuthorization)

            val restoredProcess = SessionManager(CONFIGURATION, FakeGateway { validTokens() }, store)
            restoredProcess.restore()
            val resumedUrl = restoredProcess.beginAuthorization()

            assertEquals(firstUrl, resumedUrl)
            assertEquals(pending, store.pendingAuthorization)
            assertEquals(AuthSessionState.Authorizing, restoredProcess.state.value)
        }

    @Test
    fun `changing server cancels active and restored attempts without clearing a completed sign in`() =
        runTest {
            val store = FakeStore(null)
            val gateway = FakeGateway { validTokens() }
            val manager = SessionManager(CONFIGURATION, gateway, store)
            manager.beginAuthorization()
            val first = requireNotNull(store.pendingAuthorization)
            manager.cancelPendingAuthorization()
            assertEquals(AuthSessionState.SignedOut, manager.state.value)
            assertNull(store.pendingAuthorization)
            val abandonedCallback = "${CONFIGURATION.oauthCallbackUrl}?code=old&state=${first.state}"
            assertTrue(runCatching { manager.completeAuthorization(abandonedCallback) }.exceptionOrNull() is OAuthFailure.Protocol)
            assertEquals(0, gateway.exchangeCalls)
            manager.beginAuthorization()
            val restored = SessionManager(CONFIGURATION, gateway, store)
            restored.restore()
            restored.cancelPendingAuthorization()
            assertNull(store.pendingAuthorization)
            restored.beginAuthorization()
            val next = requireNotNull(store.pendingAuthorization)
            assertTrue(next.state != first.state)
            restored.completeAuthorization("${CONFIGURATION.oauthCallbackUrl}?code=new&state=${next.state}")
            restored.cancelPendingAuthorization()
            assertTrue(restored.state.value is AuthSessionState.SignedIn)
        }

    @Test
    fun `switching server cannot interrupt a callback already completing sign in`() =
        runTest {
            val store = FakeStore(null)
            val exchange = CompletableDeferred<OAuthTokenSet>()
            val gateway = FakeGateway(exchangeResult = { exchange.await() }) { validTokens() }
            val manager = SessionManager(CONFIGURATION, gateway, store)
            manager.beginAuthorization()
            val state = requireNotNull(store.pendingAuthorization).state
            val callback = async(start = CoroutineStart.UNDISPATCHED) {
                manager.completeAuthorization("${CONFIGURATION.oauthCallbackUrl}?code=new&state=$state")
            }
            val cancel = async(start = CoroutineStart.UNDISPATCHED) { manager.cancelPendingAuthorization() }
            assertTrue(!cancel.isCompleted)
            exchange.complete(validTokens())
            callback.await()
            cancel.await()
            assertTrue(manager.state.value is AuthSessionState.SignedIn)
        }

    @Test
    fun `explicit logout clears a pending authorization`() =
        runTest {
            val store = FakeStore(null)
            val gateway = FakeGateway { validTokens() }
            val manager = SessionManager(CONFIGURATION, gateway, store)

            manager.beginAuthorization()
            manager.logout()

            assertNull(store.pendingAuthorization)

            val callback = "${CONFIGURATION.oauthCallbackUrl}?code=authorization-code&state=stale"
            val failure = runCatching { manager.completeAuthorization(callback) }.exceptionOrNull()

            assertTrue(failure is OAuthFailure.Protocol)
            assertEquals(0, gateway.exchangeCalls)
        }

    @Test
    fun `invalid refresh clears a pending authorization`() =
        runTest {
            val store = FakeStore(validCredential())
            val manager = SessionManager(CONFIGURATION, FakeGateway { throw OAuthFailure.InvalidGrant() }, store)

            manager.beginAuthorization()
            manager.restore()

            assertNull(store.pendingAuthorization)
            assertEquals(AuthSessionState.SignedOut, manager.state.value)
        }

    @Test
    fun `successful session restore invalidates an older pending authorization`() =
        runTest {
            val store = FakeStore(validCredential())
            val manager = SessionManager(CONFIGURATION, FakeGateway { validTokens() }, store)

            manager.beginAuthorization()
            manager.restore()

            assertNull(store.pendingAuthorization)
            assertTrue(manager.state.value is AuthSessionState.SignedIn)
        }

    @Test
    fun `restore removes an expired pending authorization`() =
        runTest {
            val store = FakeStore(null)
            store.pendingAuthorization =
                StoredPendingAuthorization(
                    state = "expired-state",
                    codeVerifier = "expired-verifier",
                    redirectUri = CONFIGURATION.oauthCallbackUrl,
                    createdAtEpochSeconds = 0,
                    expiresAtEpochSeconds = 1,
                    generation = 4,
                )
            val manager = SessionManager(CONFIGURATION, FakeGateway { validTokens() }, store)

            manager.restore()

            assertNull(store.pendingAuthorization)
            assertEquals(AuthSessionState.SignedOut, manager.state.value)
        }

    @Test
    fun `logout fences an already running refresh`() =
        runTest {
            val result = CompletableDeferred<OAuthTokenSet>()
            val store = FakeStore(validCredential())
            val manager = SessionManager(CONFIGURATION, FakeGateway { result.await() }, store)
            val refresh = async(start = CoroutineStart.UNDISPATCHED) { manager.accessToken() }
            manager.logout()
            result.complete(validTokens())

            assertNull(refresh.await())
            assertNull(store.credential)
            assertEquals(AuthSessionState.SignedOut, manager.state.value)
        }

    @Test
    fun `logout clears local authority before remote revocation finishes`() =
        runTest {
            val revoked = CompletableDeferred<Unit>()
            val store = FakeStore(validCredential())
            val gateway = FakeGateway(revokeResult = { revoked.await() }) { validTokens() }
            val manager = SessionManager(CONFIGURATION, gateway, store)
            manager.restore()
            val logout = async(start = CoroutineStart.UNDISPATCHED) { manager.logout() }

            assertEquals(AuthSessionState.SignedOut, manager.state.value)
            assertNull(manager.accessToken())
            revoked.complete(Unit)
            logout.await()
        }

    @Test
    fun `late authorization callback cannot sign in after logout`() =
        runTest {
            val tokens = CompletableDeferred<OAuthTokenSet>()
            val store = FakeStore(null)
            val gateway = FakeGateway(exchangeResult = { tokens.await() }) { validTokens() }
            val manager = SessionManager(CONFIGURATION, gateway, store)
            manager.beginAuthorization()
            val pending = requireNotNull(store.pendingAuthorization)
            val callback = "${CONFIGURATION.oauthCallbackUrl}?code=authorization-code&state=${pending.state}"
            val authorization = async(start = CoroutineStart.UNDISPATCHED) { runCatching { manager.completeAuthorization(callback) } }
            manager.logout()
            tokens.complete(validTokens())

            assertTrue(authorization.await().isFailure)
            assertNull(store.credential)
            assertEquals(AuthSessionState.SignedOut, manager.state.value)
        }

    @Test
    fun `old invalid refresh cannot clear a newly authorized session`() =
        runTest {
            val failure = CompletableDeferred<OAuthTokenSet>()
            val store = FakeStore(validCredential())
            val manager = SessionManager(CONFIGURATION, FakeGateway { failure.await() }, store)
            val refresh = async(start = CoroutineStart.UNDISPATCHED) { manager.accessToken() }
            manager.beginAuthorization()
            val pending = requireNotNull(store.pendingAuthorization)
            manager.completeAuthorization("${CONFIGURATION.oauthCallbackUrl}?code=new-code&state=${pending.state}")
            failure.completeExceptionally(OAuthFailure.InvalidGrant())

            assertNull(refresh.await())
            assertEquals("refresh-2", store.credential?.refreshToken)
            assertEquals("access-2", manager.accessToken())
            assertTrue(manager.state.value is AuthSessionState.SignedIn)
        }

    private class FakeStore(
        initial: StoredRefreshCredential?,
    ) : SecureSessionStore {
        var credential = initial
        var pendingAuthorization: StoredPendingAuthorization? = null
        var clearCalls = 0

        override suspend fun readRefreshCredential(): StoredRefreshCredential? = credential

        override suspend fun writeRefreshCredential(credential: StoredRefreshCredential) {
            this.credential = credential
        }

        override suspend fun clearRefreshCredential() {
            credential = null
            clearCalls += 1
        }

        override suspend fun readPendingAuthorization(): StoredPendingAuthorization? = pendingAuthorization

        override suspend fun writePendingAuthorization(authorization: StoredPendingAuthorization) {
            pendingAuthorization = authorization
        }

        override suspend fun clearPendingAuthorization() {
            pendingAuthorization = null
        }
    }

    private class FakeGateway(
        private val exchangeResult: suspend () -> OAuthTokenSet = { validTokens() },
        private val revokeResult: suspend () -> Unit = {},
        private val refreshResult: suspend () -> OAuthTokenSet,
    ) : OAuthGateway {
        var revokedToken: String? = null
        var refreshCalls = 0
        var exchangeCalls = 0

        override suspend fun exchangeAuthorizationCode(
            code: String,
            redirectUri: String,
            codeVerifier: String,
            clientId: String,
        ): OAuthTokenSet {
            exchangeCalls += 1
            return exchangeResult()
        }

        override suspend fun refresh(
            refreshToken: String,
            clientId: String,
        ): OAuthTokenSet {
            refreshCalls += 1
            return refreshResult()
        }

        override suspend fun revoke(
            refreshToken: String,
            clientId: String,
        ) {
            revokedToken = refreshToken
            revokeResult()
        }
    }

    private companion object {
        val CONFIGURATION =
            EnvironmentConfiguration(
                name = "test",
                apiBaseUrl = "https://api.gaiaframework.com/v1/",
                webBaseUrl = "https://chat.gaiaframework.com/",
                oauthClientId = "gaia-android",
                oauthCallbackUrl = "https://chat.gaiaframework.com/oauth/native/android/callback",
                accountAccessCallbackUrl = "https://chat.gaiaframework.com/account-access/native/android/callback",
                integrationCallbackUrl = "https://chat.gaiaframework.com/integrations/native/android/callback",
            )

        fun validCredential() = StoredRefreshCredential("refresh-1", Long.MAX_VALUE)

        fun validTokens() =
            OAuthTokenSet(
                accessToken = "access-2",
                refreshToken = "refresh-2",
                accessTokenExpiresAtEpochSeconds = Long.MAX_VALUE,
                refreshTokenExpiresAtEpochSeconds = Long.MAX_VALUE,
                authorizationSessionId = "session-1",
                authenticationProvider = "email",
                scope = "openid profile offline_access",
                tokenType = "Bearer",
            )
    }
}
