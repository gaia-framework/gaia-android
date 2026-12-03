package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.EditingCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.ModelCatalogDto
import com.gaiaframework.gaia.core.network.dto.ToolCatalogDto
import retrofit2.http.GET
import retrofit2.http.Query

interface ImageCatalogApi {
    @GET("models")
    suspend fun models(
        @Query("type") type: String,
    ): ModelCatalogDto

    @GET("tools")
    suspend fun tools(): ToolCatalogDto

    @GET("images/edits/capabilities")
    suspend fun editing(): EditingCapabilitiesDto
}
