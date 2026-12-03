package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.EmptyDto
import com.gaiaframework.gaia.core.network.dto.ResumeRunResponseDto
import com.gaiaframework.gaia.core.network.dto.RunExecutionStatusDto
import com.gaiaframework.gaia.core.network.dto.RunPolicyExtensionDto
import com.gaiaframework.gaia.core.network.dto.RunPolicyRevisionDto
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface RunExecutionApi {
    @GET("runs/{id}/execution")
    suspend fun runExecution(
        @Path("id") id: String,
    ): RunExecutionStatusDto

    @POST("runs/{id}/execution/extend")
    suspend fun extendRunExecution(
        @Path("id") id: String,
        @Body request: RunPolicyExtensionDto,
    ): RunPolicyRevisionDto

    @POST("runs/{id}/budget/extend")
    suspend fun extendRunBudget(
        @Path("id") id: String,
        @Body request: RunPolicyExtensionDto,
    ): JsonObject

    @POST("runs/{id}/resume")
    suspend fun resumeRun(
        @Path("id") id: String,
        @Body request: EmptyDto = EmptyDto(),
    ): ResumeRunResponseDto
}
