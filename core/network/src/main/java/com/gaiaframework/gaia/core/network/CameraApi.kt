package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.CameraAnalysisDto
import com.gaiaframework.gaia.core.network.dto.CameraAnalysisListDto
import com.gaiaframework.gaia.core.network.dto.CameraAnalysisRequestDto
import com.gaiaframework.gaia.core.network.dto.CameraCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.CameraRecordingDto
import com.gaiaframework.gaia.core.network.dto.CameraRecordingListDto
import com.gaiaframework.gaia.core.network.dto.CameraRecordingRequestDto
import com.gaiaframework.gaia.core.network.dto.CameraSessionDto
import com.gaiaframework.gaia.core.network.dto.CameraSessionListDto
import com.gaiaframework.gaia.core.network.dto.CameraSnapshotDto
import com.gaiaframework.gaia.core.network.dto.CameraStartRequestDto
import com.gaiaframework.gaia.core.network.dto.CameraViewerGrantDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface CameraApi {
    @GET("realtime-media/capabilities")
    suspend fun capabilities(): CameraCapabilitiesDto

    @GET("realtime-media/sessions")
    suspend fun sessions(
        @Query("limit") limit: Int = 100,
    ): CameraSessionListDto

    @GET("realtime-media/sessions/{id}")
    suspend fun session(
        @Path("id") id: String,
    ): CameraSessionDto

    @POST("realtime-media/sessions")
    suspend fun start(
        @Body request: CameraStartRequestDto,
    ): CameraSessionDto

    @POST("realtime-media/sessions/{id}/stop")
    suspend fun stop(
        @Path("id") id: String,
    ): CameraSessionDto

    @POST("realtime-media/sessions/{id}/viewer-grants")
    suspend fun viewer(
        @Path("id") id: String,
    ): CameraViewerGrantDto

    @POST("realtime-media/sessions/{id}/snapshots")
    suspend fun snapshot(
        @Path("id") id: String,
    ): CameraSnapshotDto

    @POST("realtime-media/sessions/{id}/recordings")
    suspend fun startRecording(
        @Path("id") id: String,
        @Body request: CameraRecordingRequestDto,
    ): CameraRecordingDto

    @GET("realtime-media/sessions/{id}/recordings")
    suspend fun recordings(
        @Path("id") id: String,
        @Query("limit") limit: Int = 100,
    ): CameraRecordingListDto

    @POST("realtime-media/recordings/{id}/stop")
    suspend fun stopRecording(
        @Path("id") id: String,
    ): CameraRecordingDto

    @POST("realtime-media/sessions/{id}/analyses")
    suspend fun analyze(
        @Path("id") id: String,
        @Body request: CameraAnalysisRequestDto,
    ): CameraAnalysisDto

    @GET("realtime-media/sessions/{id}/analyses")
    suspend fun analyses(
        @Path("id") id: String,
        @Query("limit") limit: Int = 100,
    ): CameraAnalysisListDto
}
