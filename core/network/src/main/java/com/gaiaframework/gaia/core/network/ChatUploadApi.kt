package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.ChatUploadManifestDto
import com.gaiaframework.gaia.core.network.dto.ChatUploadSessionDto
import com.gaiaframework.gaia.core.network.dto.MediaDto
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path

interface ChatUploadApi {
    @POST("media/uploads")
    suspend fun beginUpload(
        @Body manifest: ChatUploadManifestDto,
    ): ChatUploadSessionDto

    @PUT("media/uploads/{uploadId}/parts/{index}")
    suspend fun uploadPart(
        @Path("uploadId") uploadId: String,
        @Path("index") index: Int,
        @Body bytes: RequestBody,
    )

    @POST("media/uploads/{uploadId}/complete")
    suspend fun completeUpload(
        @Path("uploadId") uploadId: String,
        @Body body: JsonObject,
    ): MediaDto

    @Multipart
    @POST("media/videos")
    suspend fun uploadVideo(
        @Part video: MultipartBody.Part,
    ): MediaDto
}
