package com.gaiaframework.gaia.core.domain.auth

import com.gaiaframework.gaia.core.model.OAuthTokenSet
import com.gaiaframework.gaia.core.model.StoredRefreshCredential
import com.gaiaframework.gaia.core.model.StoredPendingAuthorization

interface OAuthGateway {
    suspend fun exchangeAuthorizationCode(
        code: String,
        redirectUri: String,
        codeVerifier: String,
        clientId: String,
    ): OAuthTokenSet

    suspend fun refresh(refreshToken: String, clientId: String): OAuthTokenSet

    suspend fun revoke(refreshToken: String, clientId: String)
}

interface SecureSessionStore {
    suspend fun readRefreshCredential(): StoredRefreshCredential?

    suspend fun writeRefreshCredential(credential: StoredRefreshCredential)

    suspend fun clearRefreshCredential()

    suspend fun readPendingAuthorization(): StoredPendingAuthorization?

    suspend fun writePendingAuthorization(authorization: StoredPendingAuthorization)

    suspend fun clearPendingAuthorization()
}

sealed class OAuthFailure(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidGrant : OAuthFailure("The GAIA authorization is no longer valid.")

    class Temporary(cause: Throwable? = null) : OAuthFailure("GAIA could not be reached. Try again when connected.", cause)

    class Protocol(message: String) : OAuthFailure(message)
}
