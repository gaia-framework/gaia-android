package com.gaiaframework.gaia.core.network

import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

@Serializable
data class McpEndpointsDto(
    val mode: String,
    val origins: List<String>,
    val servers: List<McpEndpointDto>,
)

@Serializable
data class McpEndpointDto(
    val id: String,
    val label: String,
    val url: String,
    val tools: List<String>,
)

@Serializable
data class McpAccountsDto(
    val servers: List<McpAccountDto>,
)

@Serializable
data class McpAccountDto(
    val id: String,
    val connected: Boolean,
)

@Serializable
class McpSaveDto(
    val label: String,
    val url: String,
    val tools: List<String>,
    val token: String? = null,
)

@Serializable
class McpStartDto(
    val authorizationUrl: String,
    val state: String,
)

@Serializable
class McpCompleteDto(
    val state: String,
    val code: String,
    val issuer: String,
)

interface McpApi {
    @GET("integrations/mcp/endpoints")
    suspend fun endpoints(): McpEndpointsDto

    @POST("integrations/mcp/endpoints")
    suspend fun save(
        @Body input: McpSaveDto,
    )

    @DELETE("integrations/mcp/endpoints/{id}")
    suspend fun remove(
        @Path("id") id: String,
    )

    @GET("integrations/mcp/servers")
    suspend fun accounts(): McpAccountsDto

    @DELETE("integrations/mcp/servers/{id}")
    suspend fun disconnect(
        @Path("id") id: String,
    )

    @POST("integrations/mcp/servers/{id}/connect")
    suspend fun start(
        @Path("id") id: String,
    ): McpStartDto

    @POST("integrations/mcp/servers/{id}/complete")
    suspend fun complete(
        @Path("id") id: String,
        @Body response: McpCompleteDto,
    )
}
