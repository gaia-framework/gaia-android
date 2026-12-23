package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

enum class RunStatus { QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED, WAITING_FOR_APPROVAL, WAITING_FOR_SUBAGENTS, UNKNOWN }

data class RunContent(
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
    val pendingApproval: PendingRunApproval? = null,
    val editMaskMediaId: String? = null,
)

data class Run(
    val id: String,
    val conversationId: String,
    val status: RunStatus,
    val resultMessageId: String? = null,
    val errorMessage: String? = null,
    val triggerMessageId: String? = null,
    val parentRunId: String? = null,
    val rootRunId: String? = null,
    val subagentId: String? = null,
    val statusDetail: String? = null,
    val createdAt: String? = null,
    val completedAt: String? = null,
    val triggerEditMaskMediaId: String? = null,
    val origin: String? = null,
    val watcherId: String? = null,
    val watcherCheckId: String? = null,
)

data class NewRun(
    val conversationId: String,
    val content: List<RunContent>,
    val model: String? = null,
    val instructions: String? = null,
    // null inherits the server selection. An empty list explicitly requests no tools.
    val tools: List<String>? = null,
    val providerStreamingEnabled: Boolean? = null,
    val computerId: String? = null,
    val workspaceIds: List<String>? = null,
    val settings: JsonObject? = null,
    val paintedDraft: PaintedImageDraft? = null,
    val videoUnderstanding: VideoUnderstandingRequest? = null,
    val audioUnderstanding: AudioUnderstandingRequest? = null,
    val fastMode: Boolean? = null,
)

data class AudioUnderstandingRequest(
    val startSeconds: Double,
    val endSeconds: Double,
    val review: String = "range",
)

data class VideoUnderstandingRequest(
    val execution: String? = null,
    val review: String? = null,
    val startSeconds: Double? = null,
    val endSeconds: Double? = null,
)

data class PendingRunApproval(
    val approvalRequestId: String,
    val summary: String,
    val payload: JsonElement?,
)

data class VoiceClarificationAnswerFailure(
    val commandId: String,
)

data class VoiceClarificationContext(
    val sessionId: String,
    val taskId: String,
    val taskRevision: Int,
    val holdId: String,
    val question: String,
    val answerFailure: VoiceClarificationAnswerFailure? = null,
) {
    val identity: String get() = "$sessionId/$taskId/$taskRevision/$holdId"
    val isValid: Boolean get() =
        sessionId.isNotBlank() &&
            taskId.isNotBlank() &&
            taskRevision > 0 &&
            holdId.isNotBlank() &&
            question.isNotBlank()
}

data class RunRecovery(
    val run: Run,
    val latestSequence: Long,
    val partialContent: List<RunContent>,
    val pendingApproval: PendingRunApproval?,
    val statusDetail: String? = null,
    val voiceContext: VoiceClarificationContext? = null,
    val partialMessageId: String? = null,
    val webSources: MessageWebSources? = null,
    val conversationSources: List<ConversationSource> = emptyList(),
)

data class RunEvent(
    val name: String,
    val sequence: Long?,
    val payload: JsonElement?,
) {
    val isTerminal: Boolean
        get() = name in setOf("run.completed", "run.cancelled", "run.failed", "error")

    val isExecutionPaused: Boolean
        get() = name in setOf("run.waiting_for_budget", "run.recovery_required")
}

enum class RunExecutionPause(
    val label: String,
    val notice: String,
) {
    BUDGET("Paused at execution limit", "Run paused at its execution limit. The owner can extend its limits and resume it, or cancel it."),
    RECOVERY("Paused for recovery", "Run paused for recovery. Review its saved execution state before resuming, or cancel it."),
    ;

    companion object {
        fun from(
            status: RunStatus,
            detail: String?,
        ): RunExecutionPause? =
            if (status != RunStatus.RUNNING) {
                null
            } else {
                when (detail) {
                    "waiting_for_budget" -> BUDGET
                    "waiting_for_recovery" -> RECOVERY
                    else -> null
                }
            }
    }
}

data class RunExecutionStatus(
    val runId: String,
    val settings: JsonObject?,
    val consumedToolRounds: Long,
    val compactions: Long,
    val recoveryRequired: Boolean,
    val budgetRequired: Boolean,
    val policyRevision: Long?,
    val uncertainToolCallIds: List<String>,
    val sharedBudget: JsonObject?,
)

/** Omitted limits remain unchanged; JsonNull explicitly requests an unlimited limit. */
data class RunPolicyExtension(
    val idempotencyKey: String,
    val expectedRevision: Long,
    val limits: JsonObject,
)

data class RunPolicyRevision(
    val revision: Long,
    val settings: JsonObject,
)
