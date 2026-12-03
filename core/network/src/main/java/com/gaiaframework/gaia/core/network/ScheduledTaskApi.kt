package com.gaiaframework.gaia.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

interface ScheduledTaskApi {
    @GET("tasks")
    suspend fun tasks(): List<ScheduledTaskDto>

    @GET("tasks/{id}")
    suspend fun task(
        @Path("id") id: String,
    ): ScheduledTaskDto

    @POST("tasks")
    suspend fun create(
        @Body body: JsonObject,
    ): ScheduledTaskDto

    @PUT("tasks/{id}")
    suspend fun update(
        @Path("id") id: String,
        @Body body: JsonObject,
    ): ScheduledTaskDto

    @POST("tasks/{id}/pause")
    suspend fun pause(
        @Path("id") id: String,
    )

    @POST("tasks/{id}/resume")
    suspend fun resume(
        @Path("id") id: String,
    ): ScheduledTaskDto

    @POST("tasks/{id}/cancel")
    suspend fun cancel(
        @Path("id") id: String,
    )

    @DELETE("tasks/{id}")
    suspend fun delete(
        @Path("id") id: String,
    )

    @GET("tasks/{id}/executions")
    suspend fun executions(
        @Path("id") id: String,
    ): List<ScheduledTaskExecutionDto>
}

@Serializable
data class ScheduledTaskScheduleDto(
    val timezone: String,
    val dueAt: String? = null,
    val recurrenceRule: String? = null,
)

@Serializable
data class ScheduledTaskDto(
    val id: String,
    val status: String,
    val executionMode: String,
    val schedule: ScheduledTaskScheduleDto,
    val nextTriggerAt: String,
    val conversationRoutingPolicy: String,
    val payload: JsonObject,
    val originConversationId: String? = null,
    val targetConversationId: String? = null,
    val lastErrorMessage: String? = null,
)

@Serializable
data class ScheduledTaskExecutionDto(
    val id: String,
    val status: String,
    val startedAt: String,
    val errorMessage: String? = null,
    val skipReason: String? = null,
)
