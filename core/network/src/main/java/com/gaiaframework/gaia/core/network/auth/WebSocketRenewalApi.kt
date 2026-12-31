package com.gaiaframework.gaia.core.network.auth

import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.POST

fun interface WebSocketRenewalApi {
    @POST("auth/websocket/renewal")
    suspend fun exchange(
        @Body request: WebSocketRenewalRequest,
    ): WebSocketRenewalGrant
}

@Serializable
class WebSocketRenewalRequest(
    val challenge: String,
)

@Serializable
class WebSocketRenewalGrant(
    val grant: String,
    val expiresAt: Long,
)
