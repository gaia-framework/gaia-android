package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.CancelDeskScheduleDto
import com.gaiaframework.gaia.core.network.dto.DeskBriefingDto
import com.gaiaframework.gaia.core.network.dto.DeskBriefingScheduleDto
import com.gaiaframework.gaia.core.network.dto.DeskBriefingsDto
import com.gaiaframework.gaia.core.network.dto.DeskDecisionDto
import com.gaiaframework.gaia.core.network.dto.DeskDraftCheckDto
import com.gaiaframework.gaia.core.network.dto.DeskFollowUpDto
import com.gaiaframework.gaia.core.network.dto.DeskFollowUpsDto
import com.gaiaframework.gaia.core.network.dto.DeskHomeDto
import com.gaiaframework.gaia.core.network.dto.DeskInputDto
import com.gaiaframework.gaia.core.network.dto.DeskItemDto
import com.gaiaframework.gaia.core.network.dto.DeskMessageLinkDto
import com.gaiaframework.gaia.core.network.dto.DeskMessageRequestDto
import com.gaiaframework.gaia.core.network.dto.DeskResultsDto
import com.gaiaframework.gaia.core.network.dto.DeskSearchDto
import com.gaiaframework.gaia.core.network.dto.NewDeskFollowUpDto
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Streaming

interface DeskApi {
    @GET("me/insights/mail-briefings")
    suspend fun briefings(): DeskBriefingsDto

    @POST("me/insights/mail-briefings")
    suspend fun scheduleBriefing(
        @Body request: DeskBriefingScheduleDto,
    ): DeskBriefingDto

    @DELETE("me/insights/mail-briefings/items/{id}")
    suspend fun removeBriefing(
        @Path("id") id: String,
    ): CancelDeskScheduleDto

    @GET("me/insights/mail-follow-ups")
    suspend fun followUps(): DeskFollowUpsDto

    @POST("me/insights/mail-follow-ups")
    suspend fun track(
        @Body request: NewDeskFollowUpDto,
    ): DeskFollowUpDto

    @DELETE("me/insights/mail-follow-ups/items/{id}")
    suspend fun stopTracking(
        @Path("id") id: String,
    ): CancelDeskScheduleDto

    @GET("integrations/desk")
    suspend fun home(): DeskHomeDto

    @GET("integrations/desk/items/{id}")
    suspend fun item(
        @Path("id") id: String,
    ): DeskItemDto

    @POST("integrations/desk/items/{id}/check-draft")
    suspend fun checkDraft(
        @Path("id") id: String,
        @Body request: Map<String, String> = emptyMap(),
    ): DeskDraftCheckDto

    @POST("integrations/desk/search")
    suspend fun search(
        @Body request: DeskSearchDto,
    ): DeskResultsDto

    @POST("integrations/desk/message-link")
    suspend fun messageLink(
        @Body request: DeskMessageRequestDto,
    ): DeskMessageLinkDto

    @POST("integrations/desk/prepare")
    suspend fun prepare(
        @Body request: DeskInputDto,
    ): DeskItemDto

    @POST("integrations/desk/items/{id}/decision")
    suspend fun decide(
        @Path("id") id: String,
        @Body request: DeskDecisionDto,
    ): DeskItemDto

    @Streaming
    @GET("integrations/desk/items/{id}/download")
    suspend fun download(
        @Path("id") id: String,
    ): ResponseBody
}
