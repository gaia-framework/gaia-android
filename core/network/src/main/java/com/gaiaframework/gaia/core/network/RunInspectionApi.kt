package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.ConversationInspectionDto
import com.gaiaframework.gaia.core.network.dto.ExperienceBatchDto
import com.gaiaframework.gaia.core.network.dto.FeedbackReceiptDto
import com.gaiaframework.gaia.core.network.dto.InspectionConfigurationDto
import com.gaiaframework.gaia.core.network.dto.RunEvaluationSampleDto
import com.gaiaframework.gaia.core.network.dto.RunFeedbackDto
import com.gaiaframework.gaia.core.network.dto.RunInspectionDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface RunInspectionApi {
    @GET("runs/experience/config")
    suspend fun experienceConfiguration(): InspectionConfigurationDto

    @GET("runs/conversations/{conversationId}/inspection")
    suspend fun inspectConversation(
        @Path("conversationId") conversationId: String,
        @Query("before") before: String?,
    ): ConversationInspectionDto

    @GET("runs/{id}/inspection")
    suspend fun inspectRun(
        @Path("id") id: String,
    ): RunInspectionDto

    @GET("runs/{id}/inspection/sample")
    suspend fun evaluationSample(
        @Path("id") id: String,
    ): RunEvaluationSampleDto

    @POST("runs/{id}/feedback")
    suspend fun submitRunFeedback(
        @Path("id") id: String,
        @Body feedback: RunFeedbackDto,
    ): FeedbackReceiptDto

    @POST("runs/experience")
    suspend fun reportExperience(
        @Body payload: ExperienceBatchDto,
    )
}
