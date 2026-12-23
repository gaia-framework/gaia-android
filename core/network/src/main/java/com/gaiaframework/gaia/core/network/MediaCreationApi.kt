package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.GenerationRequest
import com.gaiaframework.gaia.core.model.LayerDocumentRequest
import com.gaiaframework.gaia.core.network.dto.MediaDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Query

@Serializable
data class GenerationCatalogDto(
    val models: List<GenerationModel>,
    val defaultModel: String? = null,
)

@Serializable
data class GeneratedMediaDto(
    val media: List<MediaDto> = emptyList(),
)

@Serializable
data class LayerDocumentDto(
    val svg: String,
)

interface MediaCreationApi : ChatUploadApi {
    @GET("models")
    suspend fun models(
        @Query("type") kind: String,
    ): GenerationCatalogDto

    @GET("music/models")
    suspend fun listMusicModels(): GenerationCatalogDto

    @POST("images")
    suspend fun image(
        @Body body: GenerationRequest,
    ): GeneratedMediaDto

    @POST("music?delivery=library")
    suspend fun music(
        @Body body: GenerationRequest,
    ): GeneratedMediaDto

    @POST("videos")
    suspend fun video(
        @Body body: GenerationRequest,
    ): GeneratedMediaDto

    @Multipart
    @POST("media/images")
    suspend fun upload(
        @Part image: MultipartBody.Part,
    ): MediaDto

    @POST("images/layer-documents")
    suspend fun layerDocument(
        @Body body: LayerDocumentRequest,
    ): LayerDocumentDto

    @POST("notifications")
    suspend fun notify(
        @Body body: JsonObject,
    )
}
