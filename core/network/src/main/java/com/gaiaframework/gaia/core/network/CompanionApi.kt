package com.gaiaframework.gaia.core.network

import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path

interface CompanionApi {
    @POST("voice/sessions/{id}/companion-direction")
    suspend fun voice(
        @Path("id") id: String,
        @Body request: JsonObject,
    ): JsonObject

    @POST("runs/{id}/companion/decisions")
    suspend fun chat(
        @Path("id") id: String,
        @Body request: JsonObject,
    ): JsonObject
}
