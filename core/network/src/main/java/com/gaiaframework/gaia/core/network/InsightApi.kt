package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.insights.ClearReceiptDto
import com.gaiaframework.gaia.core.network.dto.insights.ComparisonDto
import com.gaiaframework.gaia.core.network.dto.insights.ExecuteRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightCatchUpDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightContinuityDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightDiagnosticsDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightFeedbackDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightHistoryPreviewDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightHistoryReceiptDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightHistoryRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightPageDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightPreferencesDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightPreviewDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightQuietReportDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightQuietRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightReceiptDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightReviewReceiptDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightReviewRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightSourceListDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightStatusDto
import com.gaiaframework.gaia.core.network.dto.insights.NextRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.NextReviewDto
import com.gaiaframework.gaia.core.network.dto.insights.PreviewRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.RefreshReceiptDto
import com.gaiaframework.gaia.core.network.dto.insights.ScenarioRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.VoiceOfferDto
import com.gaiaframework.gaia.core.network.dto.insights.VoiceRequestDto
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap

private const val ROOT = "me/insights"

interface InsightContinuityApi {
    @POST("$ROOT/planning/next")
    suspend fun next(
        @Body request: NextRequestDto,
    ): NextReviewDto

    @POST("$ROOT/planning/scenario")
    suspend fun scenario(
        @Body request: ScenarioRequestDto,
    ): ComparisonDto

    @POST("$ROOT/{id}/response")
    suspend fun respond(
        @Path("id") id: String,
        @Body command: JsonObject,
    ): InsightDto

    @GET("$ROOT/continuity")
    suspend fun continuity(
        @Query("projectId") projectId: String? = null,
        @Query("assistantId") assistantId: String? = null,
    ): InsightContinuityDto

    @POST("$ROOT/continuity")
    suspend fun changeContinuity(
        @Body command: JsonObject,
    ): InsightContinuityDto
}

interface InsightApi : InsightContinuityApi {
    @GET("$ROOT/status")
    suspend fun status(): InsightStatusDto

    @GET("$ROOT/diagnostics")
    suspend fun diagnostics(): InsightDiagnosticsDto

    @GET("$ROOT/catch-up")
    suspend fun catchUp(
        @Query("projectId") projectId: String? = null,
        @Query("assistantId") assistantId: String? = null,
    ): InsightCatchUpDto

    @POST("$ROOT/catch-up/acknowledge")
    suspend fun acknowledge(
        @Body body: InsightReviewRequestDto,
    ): InsightReviewReceiptDto

    @POST("$ROOT/quiet")
    suspend fun quiet(
        @Body body: InsightQuietRequestDto,
    ): InsightQuietReportDto

    @POST("$ROOT/history/preview")
    suspend fun previewHistory(
        @Body body: InsightHistoryRequestDto,
    ): InsightHistoryPreviewDto

    @POST("$ROOT/history/import")
    suspend fun importHistory(
        @Body body: InsightHistoryRequestDto,
    ): InsightHistoryReceiptDto

    @GET("$ROOT/preferences")
    suspend fun preferences(): InsightPreferencesDto

    @PATCH("$ROOT/preferences")
    suspend fun update(
        @Body patch: JsonObject,
    ): InsightPreferencesDto

    @GET("$ROOT/sources")
    suspend fun sources(
        @Query("destinationsOnly") destinationsOnly: Boolean? = null,
    ): InsightSourceListDto

    @GET(ROOT)
    suspend fun list(
        @QueryMap query: Map<String, String>,
    ): InsightPageDto

    @GET("$ROOT/briefing")
    suspend fun briefing(
        @QueryMap query: Map<String, String>,
    ): InsightPageDto

    @GET("$ROOT/{id}")
    suspend fun detail(
        @Path("id") id: String,
    ): InsightDto

    @POST("$ROOT/{id}/feedback")
    suspend fun feedback(
        @Path("id") id: String,
        @Body body: InsightFeedbackDto,
    ): InsightDto

    @POST("$ROOT/refresh")
    suspend fun refresh(
        @Body scope: JsonObject,
    ): RefreshReceiptDto

    @DELETE("$ROOT/history")
    suspend fun clearHistory(): ClearReceiptDto

    @POST("$ROOT/{id}/actions/preview")
    suspend fun preview(
        @Path("id") id: String,
        @Body body: PreviewRequestDto,
    ): InsightPreviewDto

    @POST("$ROOT/{id}/actions")
    suspend fun execute(
        @Path("id") id: String,
        @Body body: ExecuteRequestDto,
    ): InsightReceiptDto

    @POST("$ROOT/voice")
    suspend fun offer(
        @Body body: VoiceRequestDto,
    ): VoiceOfferDto
}
