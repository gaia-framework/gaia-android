package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.VoiceCallPageDto
import com.gaiaframework.gaia.core.network.dto.VoiceCatalogDto
import com.gaiaframework.gaia.core.network.dto.VoiceEntryReplayDto
import com.gaiaframework.gaia.core.network.dto.VoiceImageUploadDto
import com.gaiaframework.gaia.core.network.dto.VoiceImageUploadedDto
import com.gaiaframework.gaia.core.network.dto.VoiceRecordingsDto
import com.gaiaframework.gaia.core.network.dto.VoiceSessionSnapshotDto
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface VoiceApi {
    @GET("voice/sessions/{id}/entries/{entryId}/replay")
    suspend fun entryReplay(
        @Path("id") id: String,
        @Path("entryId") entryId: String,
    ): VoiceEntryReplayDto

    @GET("voice/sessions")
    suspend fun sessions(
        @Query("conversationId") conversationId: String,
        @Query("before") before: String?,
    ): VoiceCallPageDto

    @Streaming
    @GET("voice/sessions/{id}/recordings/export")
    suspend fun exportRecordings(
        @Path("id") id: String,
        @Query("kind") kind: String,
    ): ResponseBody

    @POST("voice/sessions/{id}/images")
    suspend fun uploadImage(
        @Path("id") id: String,
        @Body image: VoiceImageUploadDto,
    ): VoiceImageUploadedDto

    @GET("voice/models")
    suspend fun models(): VoiceCatalogDto

    @GET("voice/sessions/{id}")
    suspend fun session(
        @Path("id") id: String,
    ): VoiceSessionSnapshotDto

    @GET("voice/sessions/{id}/recordings")
    suspend fun recordings(
        @Path("id") id: String,
    ): VoiceRecordingsDto
}
