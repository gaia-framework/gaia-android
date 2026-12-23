package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class RunContentDto(
    val type: String,
    val text: String? = null,
    val url: String? = null,
    val contentItemId: String? = null,
    val mediaId: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val fileSize: Long? = null,
    val urlExpiresAt: String? = null,
    val toolInvocationId: String? = null,
    val toolId: String? = null,
    val functionName: String? = null,
    val status: String? = null,
    val displayArguments: JsonElement? = null,
    val displayResult: JsonElement? = null,
    val pendingApproval: PendingRunApprovalDto? = null,
    val editSelection: EditSelectionPreviewDto? = null,
)

@Serializable
data class EditSelectionPreviewDto(
    val maskMediaId: String,
)

@Serializable
data class EditMaskUploadDto(
    val maskSourceMediaId: String,
    val dataUrl: String,
)

@Serializable
data class EditMaskReceiptDto(
    val mediaId: String,
)

@Serializable
data class RunImageEditSelectionDto(
    val model: String,
    val maskMediaId: String,
    val maskSourceMediaId: String,
)

@Serializable
data class ToolReferenceDto(
    val name: String,
)

@Serializable
data class CreateRunDto(
    val conversationId: String,
    val content: List<RunContentDto>,
    val model: String? = null,
    val instructions: String? = null,
    val tools: List<ToolReferenceDto>? = null,
    val providerStreamingEnabled: Boolean? = null,
    val computerId: String? = null,
    val workspaceIds: List<String>? = null,
    val settings: JsonObject? = null,
    val imageEditSelection: RunImageEditSelectionDto? = null,
    val videoUnderstanding: VideoUnderstandingRequestDto? = null,
    val audioUnderstanding: AudioUnderstandingRequestDto? = null,
    val fastMode: Boolean? = null,
)

@Serializable
data class AudioUnderstandingRequestDto(
    val startSeconds: Double,
    val endSeconds: Double,
    val review: String,
)

@Serializable
data class VideoUnderstandingRequestDto(
    val execution: String? = null,
    val review: String? = null,
    val startSeconds: Double? = null,
    val endSeconds: Double? = null,
)

@Serializable
data class CreateRunResponseDto(
    val runId: String,
    val conversationId: String,
    val status: String,
    val triggerMessageId: String? = null,
)

@Serializable
data class RunDto(
    val id: String,
    val conversationId: String,
    val status: String,
    val statusDetail: String? = null,
    val resultMessageId: String? = null,
    val errorMessage: String? = null,
    val parentRunId: String? = null,
    val rootRunId: String? = null,
    val subagentId: String? = null,
    val triggerMessageId: String? = null,
    val createdAt: String? = null,
    val completedAt: String? = null,
    val origin: String? = null,
    val watcherId: String? = null,
    val watcherCheckId: String? = null,
)

@Serializable
data class RunListDto(
    val runs: List<RunDto> = emptyList(),
)

@Serializable
data class RunRecoveryPartialMessageDto(
    val messageId: String? = null,
    val contentItems: List<RunContentDto> = emptyList(),
    val webSources: JsonElement? = null,
    val conversationSources: JsonElement? = null,
)

@Serializable
data class PendingRunApprovalDto(
    val approvalRequestId: String,
    val summary: String,
    val status: String? = null,
    val gatedToolCalls: JsonElement? = null,
)

@Serializable
data class RunRecoveryDto(
    val runId: String,
    val conversationId: String,
    val status: String,
    val latestSequence: Long,
    val partialMessage: RunRecoveryPartialMessageDto? = null,
    val resultMessageId: String? = null,
    val errorMessage: String? = null,
    val pendingApproval: PendingRunApprovalDto? = null,
    val statusDetail: String? = null,
    val voiceContext: VoiceClarificationContextDto? = null,
    val createdAt: String? = null,
    val completedAt: String? = null,
)

@Serializable
data class VoiceClarificationAnswerFailureDto(
    val commandId: String,
)

@Serializable
data class VoiceClarificationContextDto(
    val sessionId: String,
    val taskId: String,
    val taskRevision: Int,
    val holdId: String,
    val question: String,
    val answerFailure: VoiceClarificationAnswerFailureDto? = null,
)

@Serializable
data class VoiceClarificationAnswerDto(
    val holdId: String,
    val text: String,
    val commandId: String,
)

@Serializable
data class VoiceClarificationAcknowledgmentDto(
    val status: String,
)

@Serializable
class EmptyDto

@Serializable
data class RunExecutionStatusDto(
    val runId: String,
    val settings: JsonObject? = null,
    val consumedToolRounds: Long = 0,
    val compactions: Long = 0,
    val recoveryRequired: Boolean = false,
    val budgetRequired: Boolean = false,
    val policyRevision: Long? = null,
    val uncertainToolCallIds: List<String> = emptyList(),
    val sharedBudget: JsonObject? = null,
)

@Serializable
data class RunPolicyExtensionDto(
    val idempotencyKey: String,
    val expectedRevision: Long,
    val limits: JsonObject,
)

@Serializable
data class RunPolicyRevisionDto(
    val revision: Long,
    val settings: JsonObject,
)

@Serializable
data class ResumeRunResponseDto(
    val runId: String,
    val status: String,
)
