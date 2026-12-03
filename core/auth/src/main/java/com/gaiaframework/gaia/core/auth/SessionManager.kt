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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionManager
    @Inject
    constructor(
        private val configuration: EnvironmentConfiguration,
        private val oauthGateway: OAuthGateway,
        private val secureStore: SecureSessionStore,
    ) {
        private val refreshMutex = Mutex()
        private val authorizationMutex = Mutex()
        private val sessionMutex = Mutex()
        private val mutableState = MutableStateFlow<AuthSessionState>(AuthSessionState.Restoring)
        private var accessToken: String? = null
        private var accessExpiryEpochSeconds: Long = 0
        private var generation: Long = 0
        private var sessionGeneration: Long? = null

        val state: StateFlow<AuthSessionState> = mutableState.asStateFlow()

        suspend fun restore() =
            refreshMutex.withLock {
                val snapshot = prepareRestore() ?: return@withLock
                runCatching {
                    acceptTokenSet(oauthGateway.refresh(snapshot.first.refreshToken, configuration.oauthClientId), snapshot.second)
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    sessionMutex.withLock {
                        if (generation == snapshot.second) {
                            when (error) {
                                is OAuthFailure.InvalidGrant -> clearLocalSession()
                                else ->
                                    mutableState.value =
                                        AuthSessionState.RecoverableError(error.message ?: "GAIA could not be reached.")
                            }
                        }
                    }
                }
            }

        private suspend fun prepareRestore(): Pair<StoredRefreshCredential, Long>? =
            sessionMutex.withLock {
                if (mutableState.value is AuthSessionState.SignedIn) return@withLock null

                val pending = readActivePendingAuthorization()
                val credential = secureStore.readRefreshCredential()

                if (credential == null || credential.absoluteExpiresAtEpochSeconds <= currentEpochSeconds()) {
                    if (pending != null) restoreSignedOutSession(pending) else clearLocalSession()
                    return@withLock null
                }
                credential to generation
            }

        suspend fun beginAuthorization(): String =
            authorizationMutex.withLock {
                sessionMutex.withLock session@{
                    val existing = secureStore.readPendingAuthorization()

                    if (existing != null &&
                        existing.expiresAtEpochSeconds > currentEpochSeconds() &&
                        existing.generation == generation
                    ) {
                        val redirect = OAuthCallbackValidator.requireValidRedirect(existing.redirectUri)
                        val restoredPkce =
                            runCatching { Pkce.restore(existing.codeVerifier, existing.state) }
                                .getOrElse { error ->
                                    secureStore.clearPendingAuthorization()
                                    throw OAuthFailure.Protocol(error.message ?: "The pending GAIA sign-in is invalid.")
                                }
                        mutableState.value = AuthSessionState.Authorizing
                        return@session HostedSignInUrl.build(configuration, restoredPkce, redirect.toString())
                    }

                    if (existing != null) secureStore.clearPendingAuthorization()

                    val redirect = OAuthCallbackValidator.requireValidRedirect(configuration.oauthCallbackUrl)
                    val pkce = Pkce.generate()
                    val hostedSignInUrl =
                        runCatching { HostedSignInUrl.build(configuration, pkce, redirect.toString()) }
                            .getOrElse { error ->
                                mutableState.value =
                                    AuthSessionState.RecoverableError(
                                        error.message ?: "GAIA development sign-in is not configured.",
                                    )
                                throw error
                            }
                    val createdAt = currentEpochSeconds()
                    secureStore.writePendingAuthorization(
                        StoredPendingAuthorization(
                            state = pkce.state,
                            codeVerifier = pkce.verifier,
                            redirectUri = redirect.toString(),
                            createdAtEpochSeconds = createdAt,
                            expiresAtEpochSeconds = createdAt + AUTHORIZATION_LIFETIME_SECONDS,
                            generation = generation,
                        ),
                    )
                    mutableState.value = AuthSessionState.Authorizing
                    hostedSignInUrl
                }
            }

        // Holding the authorization lock lets a callback that is already completing finish before a server switch.
        suspend fun completeAuthorization(callback: String) =
            authorizationMutex.withLock {
                val pending =
                    sessionMutex.withLock {
                        secureStore.readPendingAuthorization().also { secureStore.clearPendingAuthorization() }
                    } ?: noPendingAuthorization()
                val tokens =
                    runCatching { exchangeAuthorization(pending, callback) }
                        .getOrElse { authorizationFailed(it, pending.generation) }
                if (!acceptTokenSet(tokens, pending.generation, newSession = true)) {
                    throw OAuthFailure.Protocol("The GAIA sign-in request is no longer active.")
                }
            }

        private suspend fun authorizationFailed(
            error: Throwable,
            expectedGeneration: Long,
        ): Nothing {
            if (error !is CancellationException) {
                sessionMutex.withLock {
                    if (generation == expectedGeneration) {
                        mutableState.value = AuthSessionState.RecoverableError(error.message ?: "GAIA sign-in failed.")
                    }
                }
            }
            throw error
        }

        private suspend fun exchangeAuthorization(
            pending: StoredPendingAuthorization,
            callback: String,
        ): OAuthTokenSet {
            sessionMutex.withLock { requireActivePendingAuthorization(pending, generation, currentEpochSeconds()) }
            val redirect = OAuthCallbackValidator.requireValidRedirect(pending.redirectUri)
            val code = OAuthCallbackValidator.authorizationCode(callback, redirect, pending.state, configuration.confirmedIssuer)

            return oauthGateway.exchangeAuthorizationCode(
                code,
                pending.redirectUri,
                pending.codeVerifier,
                configuration.oauthClientId,
            )
        }

        suspend fun accessToken(forceRefresh: Boolean = false): String? {
            sessionMutex.withLock { cachedAccessToken(forceRefresh) }?.let { return it }
            return refreshMutex.withLock {
                sessionMutex.withLock { cachedAccessToken(forceRefresh) } ?: refreshAccessToken()
            }
        }

        suspend fun refreshAfterUnauthorized(rejectedToken: String?): String? =
            refreshMutex.withLock {
                val current = sessionMutex.withLock { cachedAccessToken(forceRefresh = false) }

                if (current != null && rejectedToken != null && current != rejectedToken) return@withLock current
                refreshAccessToken()
            }

        suspend fun logout() {
            val credential =
                sessionMutex.withLock {
                    secureStore.readRefreshCredential().also { clearLocalSession() }
                }
            credential?.let { oauthGateway.revoke(it.refreshToken, configuration.oauthClientId) }
        }

        suspend fun cancelAuthorization(expectedSessionGeneration: Long? = null) =
            authorizationMutex.withLock {
                sessionMutex.withLock {
                    val current = mutableState.value as? AuthSessionState.SignedIn
                    if (expectedSessionGeneration == null || current?.sessionGeneration == expectedSessionGeneration) clearLocalSession()
                }
            }

        /** Abandons an unfinished sign-in, for example before switching servers. A completed session is kept. */
        suspend fun cancelPendingAuthorization() =
            authorizationMutex.withLock {
                sessionMutex.withLock {
                    val state = mutableState.value
                    if (state != AuthSessionState.Authorizing && state != AuthSessionState.SignedOut) return@withLock
                    secureStore.clearPendingAuthorization()
                    mutableState.value = AuthSessionState.SignedOut
                }
            }

        private fun cachedAccessToken(forceRefresh: Boolean): String? =
            accessToken?.takeIf {
                !forceRefresh && accessExpiryEpochSeconds - currentEpochSeconds() > PROACTIVE_REFRESH_SECONDS
            }

        private suspend fun refreshAccessToken(): String? {
            val snapshot =
                sessionMutex.withLock {
                    val credential = secureStore.readRefreshCredential() ?: return@withLock null

                    if (credential.absoluteExpiresAtEpochSeconds <= currentEpochSeconds()) {
                        clearLocalSession()
                        return@withLock null
                    }
                    credential to generation
                } ?: return null
            return try {
                if (acceptTokenSet(oauthGateway.refresh(snapshot.first.refreshToken, configuration.oauthClientId), snapshot.second)) {
                    sessionMutex.withLock { accessToken }
                } else {
                    null
                }
            } catch (_: OAuthFailure.InvalidGrant) {
                sessionMutex.withLock { if (generation == snapshot.second) clearLocalSession() }
                null
            }
        }

        private suspend fun acceptTokenSet(
            tokens: OAuthTokenSet,
            expectedGeneration: Long,
            newSession: Boolean = false,
        ): Boolean =
            sessionMutex.withLock {
                if (generation != expectedGeneration) return@withLock false
                secureStore.clearPendingAuthorization()
                secureStore.writeRefreshCredential(
                    StoredRefreshCredential(tokens.refreshToken, tokens.refreshTokenExpiresAtEpochSeconds),
                )
                accessToken = tokens.accessToken
                accessExpiryEpochSeconds = tokens.accessTokenExpiresAtEpochSeconds
                generation += 1
                if (newSession || sessionGeneration == null) sessionGeneration = generation
                mutableState.value =
                    AuthSessionState.SignedIn(
                        accessExpiryEpochSeconds,
                        generation,
                        tokens.authorizationSessionId,
                        requireNotNull(sessionGeneration),
                    )
                true
            }

        // Call only while holding sessionMutex, so a stale refresh cannot restore cleared storage.
        private suspend fun clearLocalSession() {
            sessionGeneration = null
            accessToken = null
            accessExpiryEpochSeconds = 0
            generation += 1
            mutableState.value = AuthSessionState.SignedOut
            secureStore.clearRefreshCredential()
            secureStore.clearPendingAuthorization()
        }

        private suspend fun readActivePendingAuthorization(): StoredPendingAuthorization? {
            val pending = secureStore.readPendingAuthorization() ?: return null

            if (pending.expiresAtEpochSeconds <= currentEpochSeconds()) {
                secureStore.clearPendingAuthorization()
                return null
            }

            return pending
        }

        private suspend fun restoreSignedOutSession(pending: StoredPendingAuthorization) {
            secureStore.clearRefreshCredential()
            accessToken = null
            accessExpiryEpochSeconds = 0
            generation = pending.generation
            mutableState.value = AuthSessionState.SignedOut
        }

        private companion object {
            const val PROACTIVE_REFRESH_SECONDS = 60L
            const val AUTHORIZATION_LIFETIME_SECONDS = 10L * 60L
        }
    }

private fun requireActivePendingAuthorization(
    pending: StoredPendingAuthorization,
    generation: Long,
    currentEpochSeconds: Long,
) {
    if (pending.expiresAtEpochSeconds <= currentEpochSeconds || pending.generation != generation) {
        throw OAuthFailure.Protocol("The GAIA sign-in request has expired.")
    }
}

private fun noPendingAuthorization(): Nothing = throw OAuthFailure.Protocol("No GAIA sign-in is awaiting this callback.")

private fun currentEpochSeconds(): Long = Instant.now().epochSecond
