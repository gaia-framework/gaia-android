package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.ChatMediaUploads
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.CompanionRun
import com.gaiaframework.gaia.core.model.MessageWebSources
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.RunExecutionStatus
import com.gaiaframework.gaia.core.model.RunPolicyExtension
import com.gaiaframework.gaia.core.model.RunPolicyRevision
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceClarificationAnswerFailure
import com.gaiaframework.gaia.core.model.VoiceClarificationContext
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.dto.AudioUnderstandingRequestDto
import com.gaiaframework.gaia.core.network.dto.CreateRunDto
import com.gaiaframework.gaia.core.network.dto.EditMaskUploadDto
import com.gaiaframework.gaia.core.network.dto.RunContentDto
import com.gaiaframework.gaia.core.network.dto.RunDto
import com.gaiaframework.gaia.core.network.dto.RunImageEditSelectionDto
import com.gaiaframework.gaia.core.network.dto.RunPolicyExtensionDto
import com.gaiaframework.gaia.core.network.dto.ToolReferenceDto
import com.gaiaframework.gaia.core.network.dto.VideoUnderstandingRequestDto
import com.gaiaframework.gaia.core.network.dto.VoiceClarificationAnswerDto
import com.gaiaframework.gaia.core.network.stream.RunEventStreamClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkRunRepository
    @Inject
    constructor(
        private val api: GaiaApi,
        private val streams: RunEventStreamClient,
        private val recoveryStore: RunRecoveryStore,
        recoveryScheduler: RunRecoveryScheduler,
    ) : RunRepository,
        ChatMediaUploads by NetworkChatMediaUploads(api) {
        override val started = kotlinx.coroutines.flow.MutableSharedFlow<CompanionRun>(extraBufferCapacity = 8)
        private val pendingRecovery = PendingRunRecovery(recoveryStore, recoveryScheduler)

        override suspend fun create(request: NewRun): Run {
            val selection =
                request.paintedDraft?.let { draft ->
                    require(request.content.firstOrNull { it.type == "image" }?.mediaId == draft.sourceMediaId)
                    val dataUrl =
                        "data:image/png;base64," +
                            java.util.Base64
                                .getEncoder()
                                .encodeToString(draft.png)
                    val receipt = api.uploadEditMask(EditMaskUploadDto(draft.sourceMediaId, dataUrl))
                    require(receipt.mediaId.isNotBlank())
                    RunImageEditSelectionDto(draft.editor, receipt.mediaId, draft.sourceMediaId)
                }
            val response =
                api.createRun(
                    CreateRunDto(
                        conversationId = request.conversationId,
                        content = request.content.map { it.toDto() },
                        model = request.model,
                        instructions = request.instructions,
                        tools = request.tools.takeIf(List<String>::isNotEmpty)?.map(::ToolReferenceDto),
                        providerStreamingEnabled = request.providerStreamingEnabled,
                        computerId = request.computerId,
                        workspaceIds = request.workspaceIds,
                        settings = request.settings,
                        imageEditSelection = selection,
                        fastMode = request.fastMode?.takeIf { it },
                        audioUnderstanding =
                            request.audioUnderstanding?.let { AudioUnderstandingRequestDto(it.startSeconds, it.endSeconds, it.review) },
                        videoUnderstanding =
                            request.videoUnderstanding?.let {
                                VideoUnderstandingRequestDto(it.execution, it.review, it.startSeconds, it.endSeconds)
                            },
                    ),
                )
            pendingRecovery.record(response.runId)

            return Run(
                response.runId,
                response.conversationId,
                response.status.toRunStatus(),
                triggerMessageId = response.triggerMessageId,
                triggerEditMaskMediaId = selection?.maskMediaId,
            ).also { started.tryEmit(CompanionRun(it, request.content.any { part -> !part.text.isNullOrBlank() })) }
        }

        override suspend fun run(id: String): Run = api.run(id).toModel()

        override suspend fun executionStatus(id: String): RunExecutionStatus {
            val value = api.runExecution(id)
            return RunExecutionStatus(
                value.runId,
                value.settings,
                value.consumedToolRounds,
                value.compactions,
                value.recoveryRequired,
                value.budgetRequired,
                value.policyRevision,
                value.uncertainToolCallIds,
                value.sharedBudget,
            )
        }

        override suspend fun extendExecutionPolicy(
            id: String,
            request: RunPolicyExtension,
        ): RunPolicyRevision {
            val value = api.extendRunExecution(id, request.toDto())
            return RunPolicyRevision(value.revision, value.settings)
        }

        override suspend fun extendSharedBudget(
            id: String,
            request: RunPolicyExtension,
        ): JsonObject = api.extendRunBudget(id, request.toDto())

        override suspend fun resume(id: String): Run {
            val response = api.resumeRun(id)
            check(response.runId == id) { "Run resume identity did not match." }
            pendingRecovery.record(id)
            return api.run(id).toModel()
        }

        override suspend fun subagentParents(conversationId: String): List<Run> =
            api.runs(conversationId, hasSubagents = true).runs.map { it.toModel() }

        override suspend fun conversationRuns(conversationId: String): List<Run> =
            api
                .runs(conversationId, limit = 200)
                .runs
                .filter { it.conversationId == conversationId }
                .map { it.toModel() }

        override suspend fun recovery(id: String): RunRecovery {
            val value = api.runRecovery(id)

            if (value.status.toRunStatus().isTerminal()) pendingRecovery.clear(id)
            return RunRecovery(
                run =
                    Run(
                        value.runId,
                        value.conversationId,
                        value.status.toRunStatus(),
                        value.resultMessageId,
                        value.errorMessage,
                        createdAt = value.createdAt,
                        completedAt = value.completedAt,
                        statusDetail = value.statusDetail,
                    ),
                latestSequence = value.latestSequence,
                partialMessageId = value.partialMessage?.messageId,
                statusDetail = value.statusDetail,
                webSources = MessageWebSources.fromJson(value.partialMessage?.webSources),
                voiceContext =
                    value.voiceContext?.let {
                        VoiceClarificationContext(
                            it.sessionId,
                            it.taskId,
                            it.taskRevision,
                            it.holdId,
                            it.question,
                            it.answerFailure?.let { failure -> VoiceClarificationAnswerFailure(failure.commandId) },
                        )
                    },
                partialContent =
                    value.partialMessage
                        ?.contentItems
                        .orEmpty()
                        .map { it.toModel() },
                pendingApproval =
                    value.pendingApproval?.let {
                        PendingRunApproval(
                            it.approvalRequestId,
                            it.summary,
                            it.gatedToolCalls,
                        )
                    },
            )
        }

        override fun events(
            id: String,
            afterSequence: Long?,
        ): Flow<RunEvent> = streams.events(id, afterSequence).onEach { event -> if (event.isTerminal) pendingRecovery.clear(id) }

        override suspend fun cancel(id: String) {
            api.cancelRun(id)
            pendingRecovery.clear(id)
        }

        override suspend fun requestCancellation(id: String) {
            api.cancelRun(id)
        }

        override suspend fun approve(
            id: String,
            approvalRequestId: String,
        ) = api.approveRun(id, approvalRequestId)

        override suspend fun reject(
            id: String,
            approvalRequestId: String,
        ) = api.rejectRun(id, approvalRequestId)

        override suspend fun answerVoiceClarification(
            context: VoiceClarificationContext,
            text: String,
            commandId: String,
        ) {
            require(context.isValid && text.isNotBlank() && commandId.isNotBlank())

            val response =
                api.answerVoiceClarification(
                    context.sessionId,
                    context.taskId,
                    VoiceClarificationAnswerDto(context.holdId, text, commandId),
                )
            check(response.status == "accepted") { "Clarification acknowledgment is uncertain" }
        }

        override suspend fun pendingRunId(conversationId: String): String? =
            api
                .runs(conversationId, 10, activeOnly = true)
                .runs
                .firstOrNull {
                    it.conversationId == conversationId &&
                        it.id.isNotBlank() &&
                        it.status in setOf("queued", "running", "waiting_for_approval")
                }?.id

        override suspend fun pendingRunId(): String? = recoveryStore.pendingRunId()
    }

private class PendingRunRecovery(
    private val store: RunRecoveryStore,
    private val scheduler: RunRecoveryScheduler,
) {
    private val gate = Mutex()

    suspend fun record(id: String) =
        gate.withLock {
            store.setPendingRunId(id)
            scheduler.schedule()
        }

    suspend fun clear(id: String) =
        gate.withLock {
            if (store.pendingRunId() != id) return@withLock
            store.setPendingRunId(null)
            scheduler.cancel()
        }
}

private fun RunDto.toModel(): Run =
    Run(
        id,
        conversationId,
        status.toRunStatus(),
        resultMessageId,
        errorMessage,
        parentRunId = parentRunId,
        rootRunId = rootRunId,
        subagentId = subagentId,
        triggerMessageId = triggerMessageId,
        statusDetail = statusDetail,
        createdAt = createdAt,
        completedAt = completedAt,
        origin = origin,
        watcherId = watcherId,
        watcherCheckId = watcherCheckId,
    )

private fun RunContent.toDto(): RunContentDto =
    RunContentDto(
        type = type,
        text = text,
        url = url.takeIf { mediaId.isNullOrBlank() },
        contentItemId = contentItemId,
        mediaId = mediaId,
        fileName = fileName,
        mimeType = mimeType,
        fileSize = fileSize,
        urlExpiresAt = urlExpiresAt,
        toolInvocationId = toolInvocationId,
        toolId = toolId,
        functionName = functionName,
        status = status,
        displayArguments = displayArguments,
        displayResult = displayResult,
    )

private fun RunContentDto.toModel(): RunContent =
    RunContent(
        type = type,
        text = text,
        url = url,
        contentItemId = contentItemId,
        mediaId = mediaId,
        fileName = fileName,
        mimeType = mimeType,
        fileSize = fileSize,
        urlExpiresAt = urlExpiresAt,
        toolInvocationId = toolInvocationId,
        toolId = toolId,
        functionName = functionName,
        status = status,
        displayArguments = displayArguments,
        displayResult = displayResult,
        editMaskMediaId = editSelection?.maskMediaId,
        pendingApproval = pendingApproval?.let { PendingRunApproval(it.approvalRequestId, it.summary, it.gatedToolCalls) },
    )

private fun String.toRunStatus(): RunStatus =
    when (this) {
        "queued" -> RunStatus.QUEUED
        "running" -> RunStatus.RUNNING
        "completed" -> RunStatus.COMPLETED
        "failed" -> RunStatus.FAILED
        "cancelled" -> RunStatus.CANCELLED
        "waiting_for_approval" -> RunStatus.WAITING_FOR_APPROVAL
        "waiting_for_subagents" -> RunStatus.WAITING_FOR_SUBAGENTS
        else -> RunStatus.UNKNOWN
    }

private fun RunStatus.isTerminal(): Boolean = this in setOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED)

private fun RunPolicyExtension.toDto(): RunPolicyExtensionDto = RunPolicyExtensionDto(idempotencyKey, expectedRevision, limits)
