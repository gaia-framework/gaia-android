package com.gaiaframework.gaia.core.domain.chat

import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadReceipt
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.CompanionRun
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.RunExecutionStatus
import com.gaiaframework.gaia.core.model.RunPolicyExtension
import com.gaiaframework.gaia.core.model.RunPolicyRevision
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.VoiceClarificationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject

interface ChatMediaUploads {
    suspend fun uploadParts(
        source: ChatUploadSource,
        maxBytes: Long,
        partBytes: Int,
        onProgress: (ChatUploadProgress) -> Unit,
    ): ChatUploadReceipt

    suspend fun uploadVideo(
        video: ChatUploadSource,
        maxBytes: Long,
    ): String
}

interface RunRepository : ChatMediaUploads {
    /** Ephemeral, non-replayed starts. No message or attachment data crosses this boundary. */
    val started: Flow<CompanionRun>
        get() = kotlinx.coroutines.flow.emptyFlow()

    suspend fun create(request: NewRun): Run

    suspend fun run(id: String): Run

    suspend fun list(conversationId: String): List<Run> = conversationRuns(conversationId).take(100)

    suspend fun subagentParents(conversationId: String): List<Run> = list(conversationId)

    /** The server currently returns at most the latest 200 Runs; no older-page cursor exists. */
    suspend fun conversationRuns(conversationId: String): List<Run> = emptyList()

    suspend fun recovery(id: String): RunRecovery

    fun events(
        id: String,
        afterSequence: Long? = null,
    ): Flow<RunEvent>

    suspend fun cancel(id: String)

    /** Acknowledges cancellation without discarding restoration before terminal confirmation. */
    suspend fun requestCancellation(id: String) = cancel(id)

    suspend fun executionStatus(id: String): RunExecutionStatus = error("Execution status is unavailable")

    suspend fun extendExecutionPolicy(
        id: String,
        request: RunPolicyExtension,
    ): RunPolicyRevision = error("Policy extension is unavailable")

    suspend fun extendSharedBudget(
        id: String,
        request: RunPolicyExtension,
    ): JsonObject = error("Budget extension is unavailable")

    suspend fun resume(id: String): Run = error("Run resumption is unavailable")

    suspend fun approve(
        id: String,
        approvalRequestId: String,
    )

    suspend fun reject(
        id: String,
        approvalRequestId: String,
    )

    suspend fun answerVoiceClarification(
        context: VoiceClarificationContext,
        text: String,
        commandId: String,
    ) {
        error("Voice clarification is unavailable")
    }

    suspend fun pendingRunId(): String?

    suspend fun pendingRunId(conversationId: String): String?
}

interface RunRecoveryStore {
    suspend fun pendingRunId(): String?

    suspend fun setPendingRunId(runId: String?)
}

interface RunRecoveryScheduler {
    suspend fun schedule()

    suspend fun cancel()
}
