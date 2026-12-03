package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.EmptyDto
import com.gaiaframework.gaia.core.network.dto.RunDto
import com.gaiaframework.gaia.core.network.dto.SpawnSubagentDto
import com.gaiaframework.gaia.core.network.dto.SubagentDto
import com.gaiaframework.gaia.core.network.dto.SubagentFollowUpDto
import com.gaiaframework.gaia.core.network.dto.SubagentListDto
import com.gaiaframework.gaia.core.network.dto.SubagentRunListDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface SubagentApi {
    @POST("runs/{parentRunId}/subagents")
    suspend fun spawn(
        @Path("parentRunId") parentRunId: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: SpawnSubagentDto,
    ): SubagentDto

    @GET("runs/{parentRunId}/subagents")
    suspend fun list(
        @Path("parentRunId") parentRunId: String,
        @Query("cursor") cursor: String? = null,
    ): SubagentListDto

    @GET("subagents/{id}")
    suspend fun get(
        @Path("id") id: String,
    ): SubagentDto

    @GET("subagents/{id}/runs")
    suspend fun runs(
        @Path("id") id: String,
        @Query("cursor") cursor: String? = null,
    ): SubagentRunListDto

    @POST("subagents/{id}/runs")
    suspend fun followUp(
        @Path("id") id: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: SubagentFollowUpDto,
    ): RunDto

    @POST("subagents/{id}/close")
    suspend fun close(
        @Path("id") id: String,
        @Body request: EmptyDto = EmptyDto(),
    ): SubagentDto
}
