package com.gaiaframework.gaia.core.network.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.POST

interface OAuthApi {
    @FormUrlEncoded
    @POST("oauth/token")
    suspend fun exchange(
        @Field("grant_type") grantType: String,
        @Field("client_id") clientId: String,
        @Field("code") code: String,
        @Field("redirect_uri") redirectUri: String,
        @Field("code_verifier") codeVerifier: String,
    ): OAuthTokenResponse

    @FormUrlEncoded
    @POST("oauth/token")
    suspend fun refresh(
        @Field("grant_type") grantType: String,
        @Field("client_id") clientId: String,
        @Field("refresh_token") refreshToken: String,
    ): OAuthTokenResponse

    @FormUrlEncoded
    @POST("oauth/revoke")
    suspend fun revoke(
        @Field("client_id") clientId: String,
        @Field("token") token: String,
        @Field("token_type_hint") tokenTypeHint: String,
    )
}

@Serializable
data class OAuthTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Long,
    @SerialName("token_type") val tokenType: String,
    val scope: String? = null,
    val session: OAuthAuthorizationSessionResponse,
)

@Serializable
data class OAuthAuthorizationSessionResponse(
    val id: String,
    val expiresAt: String,
    val authenticationProvider: String? = null,
)
