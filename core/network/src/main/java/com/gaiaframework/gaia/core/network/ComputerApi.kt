package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.ComputerCreateDto
import com.gaiaframework.gaia.core.network.dto.ComputerDto
import com.gaiaframework.gaia.core.network.dto.ComputerInventoryDto
import com.gaiaframework.gaia.core.network.dto.ComputerOperationDto
import com.gaiaframework.gaia.core.network.dto.ComputerWorkspacePageDto
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface ComputerApi {
    @GET("computers")
    suspend fun computers(
        @Query("conversationId") conversationId: String?,
        @Query("cursor") cursor: String?,
    ): ComputerInventoryDto

    @GET("computers/{id}")
    suspend fun computer(@Path("id") id: String): ComputerDto

    @POST("computers")
    suspend fun createComputer(@Body request: ComputerCreateDto): ComputerDto

    @PUT("computers/preference")
    suspend fun setComputerPreference(@Body request: JsonObject)

    @GET("computers/{id}/workspaces")
    suspend fun computerWorkspaces(
        @Path("id") id: String,
        @Query("cursor") cursor: String?,
    ): ComputerWorkspacePageDto

    @POST("computers/{id}/operations")
    suspend fun operateComputer(@Path("id") id: String, @Body request: ComputerOperationDto): JsonElement
}
