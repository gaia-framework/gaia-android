package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.activity.ActivityBriefingDto
import com.gaiaframework.gaia.core.network.dto.activity.ActivityCountsDto
import com.gaiaframework.gaia.core.network.dto.activity.ActivityItemDto
import com.gaiaframework.gaia.core.network.dto.activity.ActivityPageDto
import com.gaiaframework.gaia.core.network.dto.activity.AdviceRequestDto
import com.gaiaframework.gaia.core.network.dto.activity.AdviceReviewDto
import com.gaiaframework.gaia.core.network.dto.activity.AppointmentChoicesDto
import com.gaiaframework.gaia.core.network.dto.activity.AssignmentCommandDto
import com.gaiaframework.gaia.core.network.dto.activity.BriefingChangeDto
import com.gaiaframework.gaia.core.network.dto.activity.ClearSelectionDto
import com.gaiaframework.gaia.core.network.dto.activity.CreateHandoffDto
import com.gaiaframework.gaia.core.network.dto.activity.DelegationCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.activity.DelegationPolicyDto
import com.gaiaframework.gaia.core.network.dto.activity.HandoffCodeDto
import com.gaiaframework.gaia.core.network.dto.activity.HandoffDto
import com.gaiaframework.gaia.core.network.dto.activity.ProposalRequestDto
import com.gaiaframework.gaia.core.network.dto.activity.RevokeHandoffDto
import com.gaiaframework.gaia.core.network.dto.activity.SelectedPlanDto
import com.gaiaframework.gaia.core.network.dto.activity.SelectionDto
import com.gaiaframework.gaia.core.network.dto.activity.SelectionReceiptDto
import com.gaiaframework.gaia.core.network.dto.activity.SelectionRequestDto
import com.gaiaframework.gaia.core.network.dto.activity.StartAssignmentDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface ActivityApi {
    @POST("me/delegations/advice")
    suspend fun advice(
        @Body request: AdviceRequestDto,
    ): AdviceReviewDto

    @GET("me/activity/continuity")
    suspend fun briefing(
        @Query("projectId") projectId: String?,
        @Query("assistantId") assistantId: String?,
    ): ActivityBriefingDto

    @POST("me/activity/continuity")
    suspend fun updateBriefing(
        @Body change: BriefingChangeDto,
    ): ActivityBriefingDto

    @GET("me/delegations/capabilities")
    suspend fun capabilities(): DelegationCapabilitiesDto

    @GET("me/delegations/appointments")
    suspend fun appointments(): AppointmentChoicesDto

    @POST("me/delegations/policy")
    suspend fun policy(
        @Body change: DelegationPolicyDto,
    ): DelegationCapabilitiesDto

    @GET("me/activity/summary")
    suspend fun summary(): ActivityCountsDto

    @GET("me/activity")
    suspend fun list(
        @Query("section") section: String,
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = 30,
    ): ActivityPageDto

    @GET("me/delegations/{id}")
    suspend fun assignment(
        @Path("id") id: String,
    ): ActivityItemDto

    @POST("me/delegations/proposals")
    suspend fun propose(
        @Body request: ProposalRequestDto,
    ): ActivityItemDto

    @POST("me/delegations")
    suspend fun start(
        @Body request: StartAssignmentDto,
    ): ActivityItemDto

    @POST("me/delegations/{id}/commands")
    suspend fun command(
        @Path("id") id: String,
        @Body request: AssignmentCommandDto,
    ): ActivityItemDto

    @POST("me/context/selections")
    suspend fun select(
        @Body request: SelectionRequestDto,
    ): SelectionDto

    @POST("me/context/selections/resolve")
    suspend fun resolve(
        @Body request: SelectionReceiptDto,
    ): SelectedPlanDto

    @POST("me/context/selections/clear")
    suspend fun clear(
        @Body request: SelectionReceiptDto,
    ): ClearSelectionDto

    @POST("me/context/handoffs")
    suspend fun handoff(
        @Body request: CreateHandoffDto,
    ): HandoffDto

    @POST("me/context/handoffs/claim")
    suspend fun claim(
        @Body request: HandoffCodeDto,
    ): ActivityItemDto

    @POST("me/context/handoffs/revoke")
    suspend fun revoke(
        @Body request: HandoffCodeDto,
    ): RevokeHandoffDto
}
