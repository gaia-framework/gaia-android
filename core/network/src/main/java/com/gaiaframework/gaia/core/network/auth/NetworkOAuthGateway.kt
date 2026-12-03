package com.gaiaframework.gaia.core.network.auth

import com.gaiaframework.gaia.core.domain.auth.OAuthFailure
import com.gaiaframework.gaia.core.domain.auth.OAuthGateway
import com.gaiaframework.gaia.core.model.OAuthTokenSet
import retrofit2.HttpException
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkOAuthGateway @Inject constructor(
    private val api: OAuthApi,
) : OAuthGateway {
    override suspend fun exchangeAuthorizationCode(
        code: String,
        redirectUri: String,
        codeVerifier: String,
        clientId: String,
    ): OAuthTokenSet =
        request {
            api.exchange(
                grantType = "authorization_code",
                clientId = clientId,
                code = code,
                redirectUri = redirectUri,
                codeVerifier = codeVerifier,
            ).toModel()
        }

    override suspend fun refresh(refreshToken: String, clientId: String): OAuthTokenSet =
        request { api.refresh("refresh_token", clientId, refreshToken).toModel() }

    override suspend fun revoke(refreshToken: String, clientId: String) {
        request { api.revoke(clientId, refreshToken, "refresh_token") }
    }

    private suspend fun <T> request(block: suspend () -> T): T =
        try {
            block()
        } catch (error: HttpException) {
            if (error.code() == 400 || error.code() == 401) throw OAuthFailure.InvalidGrant()
            throw OAuthFailure.Temporary(error)
        } catch (error: IOException) {
            throw OAuthFailure.Temporary(error)
        }

    private fun OAuthTokenResponse.toModel(): OAuthTokenSet {
        val now = Instant.now().epochSecond
        val absoluteExpiry =
            runCatching { Instant.parse(session.expiresAt).epochSecond }
                .getOrElse { throw OAuthFailure.Protocol("GAIA returned an invalid authorization-session expiry.") }
        if (absoluteExpiry <= now) {
            throw OAuthFailure.Protocol("GAIA returned an expired authorization session.")
        }
        return OAuthTokenSet(
            accessToken = accessToken,
            refreshToken = refreshToken,
            accessTokenExpiresAtEpochSeconds = now + expiresIn,
            refreshTokenExpiresAtEpochSeconds = absoluteExpiry,
            authorizationSessionId = session.id,
            authenticationProvider = session.authenticationProvider,
            scope = scope,
            tokenType = tokenType,
        )
    }

}
