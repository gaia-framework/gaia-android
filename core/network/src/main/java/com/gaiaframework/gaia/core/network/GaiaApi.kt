package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.ConversationDto
import com.gaiaframework.gaia.core.network.dto.ConversationListDto
import com.gaiaframework.gaia.core.network.dto.CreateConversationDto
import com.gaiaframework.gaia.core.network.dto.CreateRunDto
import com.gaiaframework.gaia.core.network.dto.CreateRunResponseDto
import com.gaiaframework.gaia.core.network.dto.EditMaskReceiptDto
import com.gaiaframework.gaia.core.network.dto.EditMaskUploadDto
import com.gaiaframework.gaia.core.network.dto.EmptyDto
import com.gaiaframework.gaia.core.network.dto.MessagePageDto
import com.gaiaframework.gaia.core.network.dto.PinConversationDto
import com.gaiaframework.gaia.core.network.dto.ReadConversationDto
import com.gaiaframework.gaia.core.network.dto.RenameConversationDto
import com.gaiaframework.gaia.core.network.dto.RunDto
import com.gaiaframework.gaia.core.network.dto.RunListDto
import com.gaiaframework.gaia.core.network.dto.RunRecoveryDto
import com.gaiaframework.gaia.core.network.dto.UpdateDelegationDto
import com.gaiaframework.gaia.core.network.dto.UpdateInstructionsDto
import com.gaiaframework.gaia.core.network.dto.VoiceClarificationAcknowledgmentDto
import com.gaiaframework.gaia.core.network.dto.VoiceClarificationAnswerDto
import com.gaiaframework.gaia.core.network.dto.WorkUpdatesDto
import kotlinx.serialization.json.JsonElement
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap

interface ChatPolicyApi : ChatDefaultsApi {
    @PUT("conversations/{id}")
    suspend fun updateFresh(
        @Path("id") id: String,
        @Body request: com.gaiaframework.gaia.core.network.dto.FreshChatDto,
    )

    @PUT("conversations/{id}")
    suspend fun updateWorkUpdates(
        @Path("id") id: String,
        @Body request: WorkUpdatesDto,
    )
}

interface ConversationNavigationApi {
    @GET("conversations/{id}/messages/page")
    suspend fun messagePage(
        @Path("id") id: String,
        @QueryMap parameters: Map<String, String>,
    ): MessagePageDto

    @PUT("conversations/{id}/pin")
    suspend fun pinConversation(
        @Path("id") id: String,
        @Body request: PinConversationDto,
    ): ConversationDto
}

interface GaiaApi :
    ConversationNavigationApi,
    ChatPolicyApi,
    ChatUploadApi,
    ComputerApi,
    RunInspectionApi,
    RunExecutionApi {
    @GET("conversations")
    suspend fun conversations(): ConversationListDto

    @GET("conversations/{id}")
    suspend fun conversation(
        @Path("id") id: String,
    ): ConversationDto

    @GET("conversations/{id}/messages")
    suspend fun conversationMessages(
        @Path("id") id: String,
        @Query("includeIntermediate") includeIntermediate: Boolean,
    ): JsonElement

    @POST("conversations")
    suspend fun createConversation(
        @Body request: CreateConversationDto,
    ): ConversationDto

    @POST("conversations/{id}/read")
    suspend fun markConversationRead(
        @Path("id") id: String,
        @Body request: ReadConversationDto,
    )

    @PUT("conversations/{id}/instructions")
    suspend fun updateConversationInstructions(
        @Path("id") id: String,
        @Body request: UpdateInstructionsDto,
    )

    @PUT("conversations/{id}")
    suspend fun updateConversationDelegation(
        @Path("id") id: String,
        @Body request: UpdateDelegationDto,
    )

    @DELETE("conversations/{id}")
    suspend fun deleteConversation(
        @Path("id") id: String,
    )

    @PUT("conversations/{id}")
    suspend fun renameConversation(
        @Path("id") id: String,
        @Body request: RenameConversationDto,
    )

    @POST("images/edits/masks")
    suspend fun uploadEditMask(
        @Body request: EditMaskUploadDto,
    ): EditMaskReceiptDto

    @POST("runs")
    suspend fun createRun(
        @Body request: CreateRunDto,
    ): CreateRunResponseDto

    @GET("runs/{id}")
    suspend fun run(
        @Path("id") id: String,
    ): RunDto

    @GET("runs")
    suspend fun runs(
        @Query("conversationId") conversationId: String,
        @Query("limit") limit: Int = 100,
        @Query("hasSubagents") hasSubagents: Boolean? = null,
        @Query("activeOnly") activeOnly: Boolean? = null,
    ): RunListDto

    @GET("runs/{id}/recovery")
    suspend fun runRecovery(
        @Path("id") id: String,
    ): RunRecoveryDto

    @POST("voice/sessions/{sessionId}/tasks/{taskId}/clarifications")
    suspend fun answerVoiceClarification(
        @Path("sessionId") sessionId: String,
        @Path("taskId") taskId: String,
        @Body request: VoiceClarificationAnswerDto,
    ): VoiceClarificationAcknowledgmentDto

    @POST("runs/{id}/cancel")
    suspend fun cancelRun(
        @Path("id") id: String,
        @Body request: EmptyDto = EmptyDto(),
    )

    @POST("runs/{id}/approvals/{approvalId}/approve")
    suspend fun approveRun(
        @Path("id") id: String,
        @Path("approvalId") approvalId: String,
        @Body request: EmptyDto = EmptyDto(),
    )

    @POST("runs/{id}/approvals/{approvalId}/reject")
    suspend fun rejectRun(
        @Path("id") id: String,
        @Path("approvalId") approvalId: String,
        @Body request: EmptyDto = EmptyDto(),
    )
}
