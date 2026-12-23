package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamEvents
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamReceipt
import com.gaiaframework.gaia.core.model.AgentTeamTask
import com.gaiaframework.gaia.core.network.dto.TeamAssignmentDto
import com.gaiaframework.gaia.core.network.dto.TeamDecisionDto
import com.gaiaframework.gaia.core.network.dto.TeamEditDto
import com.gaiaframework.gaia.core.network.dto.TeamPlanDto
import com.gaiaframework.gaia.core.network.dto.TeamPresetDto
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface AgentTeamsClient {
    @GET("agent-teams")
    suspend fun catalog(): AgentTeamCatalog

    @POST("agent-teams")
    suspend fun createPreset(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: TeamPresetDto,
    ): AgentTeamPreset

    @PUT("agent-teams/{id}")
    suspend fun updatePreset(
        @Path("id") id: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: TeamPresetDto,
    ): AgentTeamPreset

    @DELETE("agent-teams/{id}")
    suspend fun deletePreset(
        @Path("id") id: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Query("expectedRevision") revision: Long,
    )

    @GET("runs/{root}/team")
    suspend fun board(
        @Path("root") root: String,
    ): AgentTeam

    @GET("runs/{root}/team/events")
    suspend fun events(
        @Path("root") root: String,
        @Query("after") after: Long,
        @Query("limit") limit: Int = 50,
    ): AgentTeamEvents

    @GET("runs/{root}/team/tasks/{key}")
    suspend fun task(
        @Path("root") root: String,
        @Path("key") key: String,
    ): AgentTeamTask

    @POST("runs/{root}/team")
    suspend fun plan(
        @Path("root") root: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: TeamPlanDto,
    ): AgentTeam

    @POST("runs/{root}/team/edits")
    suspend fun edit(
        @Path("root") root: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: TeamEditDto,
    ): AgentTeam

    @POST("runs/{root}/team/tasks/{key}/attempts")
    suspend fun assign(
        @Path("root") root: String,
        @Path("key") key: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: TeamAssignmentDto,
    ): AgentTeamReceipt

    @POST("runs/{root}/team/tasks/{key}/decisions")
    suspend fun decide(
        @Path("root") root: String,
        @Path("key") key: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: TeamDecisionDto,
    ): AgentTeam
}
