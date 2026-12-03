package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.FlexibleTimestampSerializer
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface ApiKeysApi {
    @GET("users/me/api-keys")
    suspend fun keys(): List<PersonalApiKeyDto>

    @POST("users/me/api-keys")
    suspend fun create(
        @Body request: CreateApiKeyDto,
    ): CreatedApiKeyDto

    @DELETE("users/me/api-keys/{id}")
    suspend fun revoke(
        @Path("id") id: String,
    )
}

@Serializable
data class PersonalApiKeyDto(
    val id: String,
    val name: String,
    @Serializable(with = FlexibleTimestampSerializer::class) val createdAt: String? = null,
    @Serializable(with = FlexibleTimestampSerializer::class) val lastUsedAt: String? = null,
    @Serializable(with = FlexibleTimestampSerializer::class) val revokedAt: String? = null,
)

@Serializable
data class CreateApiKeyDto(
    val name: String,
)

@Serializable
class CreatedApiKeyDto(
    val apiKey: String,
) {
    override fun toString(): String = "CreatedApiKeyDto(<redacted>)"
}
