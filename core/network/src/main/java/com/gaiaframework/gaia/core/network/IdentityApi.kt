package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.IdentityDetailDto
import com.gaiaframework.gaia.core.network.dto.IdentityEditDto
import com.gaiaframework.gaia.core.network.dto.IdentityEntryDto
import com.gaiaframework.gaia.core.network.dto.IdentityPageDto
import com.gaiaframework.gaia.core.network.dto.IdentityRemovalImpactDto
import com.gaiaframework.gaia.core.network.dto.IdentitySettingsDto
import com.gaiaframework.gaia.core.network.dto.ReflectionReceiptDto
import com.gaiaframework.gaia.core.network.dto.SetIdentityModeDto
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap

interface IdentityApi {
    @GET("{root}/identity")
    suspend fun settings(
        @Path("root", encoded = true) root: String,
    ): IdentitySettingsDto

    @PUT("{root}/identity")
    suspend fun setMode(
        @Path("root", encoded = true) root: String,
        @Body body: SetIdentityModeDto,
    ): IdentitySettingsDto

    @GET("{root}/identity/journal")
    suspend fun journal(
        @Path("root", encoded = true) root: String,
        @QueryMap parameters: Map<String, String>,
    ): IdentityPageDto

    @GET("{root}/identity/changes")
    suspend fun changes(
        @Path("root", encoded = true) root: String,
        @Query("projectId") projectId: String?,
        @Query("cursor") cursor: String?,
    ): IdentityPageDto

    @POST("{root}/identity/journal/{id}/share")
    suspend fun share(
        @Path("root", encoded = true) root: String,
        @Path("id") id: String,
        @Body body: IdentityEditDto,
    ): IdentityEntryDto

    @GET("{root}/identity/profile")
    suspend fun profile(
        @Path("root", encoded = true) root: String,
        @Query("projectId") projectId: String?,
    ): IdentityPageDto

    @GET("{root}/identity/journal/impact")
    suspend fun journalImpact(
        @Path("root", encoded = true) root: String,
    ): IdentityRemovalImpactDto

    @GET("{root}/identity/journal/{id}/impact")
    suspend fun entryImpact(
        @Path("root", encoded = true) root: String,
        @Path("id") id: String,
    ): IdentityRemovalImpactDto

    @GET("{root}/identity/journal/{id}")
    suspend fun detail(
        @Path("root", encoded = true) root: String,
        @Path("id") id: String,
    ): IdentityDetailDto

    @GET("{root}/identity/journal/{id}/revisions")
    suspend fun revisions(
        @Path("root", encoded = true) root: String,
        @Path("id") id: String,
    ): IdentityPageDto

    @PATCH("{root}/identity/journal/{id}")
    suspend fun update(
        @Path("root", encoded = true) root: String,
        @Path("id") id: String,
        @Body body: IdentityEditDto,
    ): IdentityEntryDto

    @DELETE("{root}/identity/journal/{id}")
    suspend fun forget(
        @Path("root", encoded = true) root: String,
        @Path("id") id: String,
        @Query("revision") revision: Long,
    )

    @POST("{root}/identity/reflect")
    suspend fun reflect(
        @Path("root", encoded = true) root: String,
        @Body body: JsonObject,
    ): ReflectionReceiptDto

    @DELETE("{root}/identity/journal")
    suspend fun reset(
        @Path("root", encoded = true) root: String,
    )
}
