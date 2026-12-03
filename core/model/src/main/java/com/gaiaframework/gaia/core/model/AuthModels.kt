package com.gaiaframework.gaia.core.model

data class OAuthTokenSet(
    val accessToken: String,
    val refreshToken: String,
    val accessTokenExpiresAtEpochSeconds: Long,
    val refreshTokenExpiresAtEpochSeconds: Long,
    val authorizationSessionId: String,
    val authenticationProvider: String?,
    val scope: String?,
    val tokenType: String,
)

data class StoredRefreshCredential(
    val refreshToken: String,
    val absoluteExpiresAtEpochSeconds: Long,
)

data class StoredPendingAuthorization(
    val state: String,
    val codeVerifier: String,
    val redirectUri: String,
    val createdAtEpochSeconds: Long,
    val expiresAtEpochSeconds: Long,
    val generation: Long,
)

sealed interface AuthSessionState {
    data object Restoring : AuthSessionState

    data object SignedOut : AuthSessionState

    data object Authorizing : AuthSessionState

    data class SignedIn(
        val accessTokenExpiresAtEpochSeconds: Long,
        val generation: Long,
        val authorizationSessionId: String = "",
        val sessionGeneration: Long = generation,
    ) : AuthSessionState

    data class RecoverableError(
        val message: String,
    ) : AuthSessionState
}

val AuthSessionState.shouldClearPrivateMedia: Boolean
    get() = this !is AuthSessionState.SignedIn && this != AuthSessionState.Restoring
