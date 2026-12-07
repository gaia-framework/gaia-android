package com.gaiaframework.gaia.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

interface WatcherApi {
    @GET("watchers")
    suspend fun list(): WatcherListDto

    @GET("watchers/{id}/checks/{checkId}")
    suspend fun check(
        @Path("id") id: String,
        @Path("checkId") checkId: String,
    ): WatcherCheckResponseDto

    @GET("watchers/{id}/checks")
    suspend fun history(
        @Path("id") id: String,
    ): WatcherHistoryDto

    @POST("watchers")
    suspend fun create(
        @Body body: JsonObject,
    )

    @PATCH("watchers/{id}")
    suspend fun update(
        @Path("id") id: String,
        @Body body: JsonObject,
    )

    @POST("watchers/{id}/pause")
    suspend fun pause(
        @Path("id") id: String,
    )

    @POST("watchers/{id}/resume")
    suspend fun resume(
        @Path("id") id: String,
    )

    @DELETE("watchers/{id}")
    suspend fun delete(
        @Path("id") id: String,
    )
}

@Serializable
data class WatcherListDto(
    val watchers: List<WatcherDto>,
)

@Serializable
data class WatcherCheckResponseDto(
    val check: WatcherCheckDto,
)

@Serializable
data class WatcherHistoryDto(
    val checks: List<WatcherCheckDto>,
)

@Serializable
data class WatcherDto(
    val id: String,
    val name: String,
    val instruction: String,
    val status: String,
    val observe: JsonObject,
    val schedule: JsonObject? = null,
    val repeat: String,
    val lastError: String? = null,
    val nextCheckAt: String? = null,
    val matchBehavior: String = "condition",
    val firstCheck: String = "evaluate",
    val onMatch: String = "notify",
    val conversationId: String? = null,
    val comparison: JsonObject? = null,
    val cooldownSeconds: Int? = null,
    val lookupTools: List<String> = emptyList(),
    val actionTools: List<String> = emptyList(),
    val model: String? = null,
    val contextScope: JsonObject? = null,
    val engine: String? = null,
)

@Serializable
data class WatcherCheckDto(
    val id: String,
    val scheduledAt: String,
    val status: String,
    val decision: String? = null,
    val summary: String? = null,
    val deliveryStatus: String? = null,
    val gapStartedAt: String? = null,
    val gapEndedAt: String? = null,
)
