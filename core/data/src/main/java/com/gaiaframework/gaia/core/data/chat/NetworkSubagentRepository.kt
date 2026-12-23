package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.PendingSubagentOperation
import com.gaiaframework.gaia.core.domain.chat.SubagentOperationKind
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentPage
import com.gaiaframework.gaia.core.model.SubagentProgressReport
import com.gaiaframework.gaia.core.model.SubagentRunPage
import com.gaiaframework.gaia.core.model.normalizeSubagentName
import com.gaiaframework.gaia.core.network.SubagentApi
import com.gaiaframework.gaia.core.network.dto.RunContentDto
import com.gaiaframework.gaia.core.network.dto.RunDto
import com.gaiaframework.gaia.core.network.dto.SpawnSubagentDto
import com.gaiaframework.gaia.core.network.dto.SubagentDto
import com.gaiaframework.gaia.core.network.dto.SubagentFollowUpDto
import com.gaiaframework.gaia.core.network.mappedApiCall
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkSubagentRepository
    @Inject
    constructor(
        private val api: SubagentApi,
        private val operations: SubagentOperationStore,
    ) : SubagentRepository {
        override val authorizationScope = operations.authorizationScope

        override fun pendingOperation(): PendingSubagentOperation? = operations.pendingOperation()

        override suspend fun spawn(
            parentRunId: String,
            task: String,
            assistantId: String?,
            idempotencyKey: String,
            name: String,
        ): Subagent {
            val normalizedName = normalizeSubagentName(name)
            return admit(
                PendingSubagentOperation(SubagentOperationKind.SPAWN, parentRunId, task, assistantId, name = normalizedName),
                idempotencyKey,
            ) {
                api.spawn(parentRunId, it, SpawnSubagentDto(normalizedName, task, assistantId)).toModel()
            }
        }

        override suspend fun list(
            parentRunId: String,
            cursor: String?,
        ): SubagentPage =
            mappedApiCall {
                api.list(parentRunId, cursor).let {
                    SubagentPage(it.subagents.map(SubagentDto::toModel), it.nextCursor, it.team, it.teamMode)
                }
            }

        override suspend fun get(id: String): Subagent = mappedApiCall { api.get(id).toModel() }

        override suspend fun runs(
            id: String,
            cursor: String?,
        ): SubagentRunPage = mappedApiCall { api.runs(id, cursor).let { SubagentRunPage(it.runs.map(RunDto::toModel), it.nextCursor) } }

        override suspend fun followUp(
            id: String,
            text: String,
            idempotencyKey: String,
        ): Run =
            admit(PendingSubagentOperation(SubagentOperationKind.FOLLOW_UP, id, text), idempotencyKey) {
                api.followUp(id, it, SubagentFollowUpDto(listOf(RunContentDto(type = "text", text = text)))).toModel()
            }

        override suspend fun followUpForParent(
            id: String,
            text: String,
            idempotencyKey: String,
            parentRunId: String,
        ): Run =
            admit(PendingSubagentOperation(SubagentOperationKind.FOLLOW_UP, id, text, parentRunId = parentRunId), idempotencyKey) {
                api.followUp(id, it, SubagentFollowUpDto(listOf(RunContentDto(type = "text", text = text)), parentRunId)).toModel()
            }

        override suspend fun close(id: String): Subagent = mappedApiCall { api.close(id).toModel() }

        private suspend fun <T> admit(
            intent: PendingSubagentOperation,
            proposedKey: String,
            request: suspend (String) -> T,
        ): T {
            val operation = operations.acquire(intent, proposedKey)
            try {
                val result = mappedApiCall { request(operation.key) }
                operations.acknowledge(operation)
                return result
            } catch (error: GaiaServiceException) {
                val parentClosed = error.statusCode == 409 && error.errorCode in setOf("parent_run_closed", "subagent_parent_closed")
                val definiteRejection = error.statusCode in 400..499 && error.statusCode !in setOf(408, 409, 429) && error.retryable != true
                if (parentClosed || definiteRejection) {
                    operations.acknowledge(operation)
                }
                throw error
            }
        }
    }

private fun SubagentDto.toModel(): Subagent =
    Subagent(
        id,
        parentRunId,
        rootRunId,
        conversationId,
        state,
        revision,
        currentRunId,
        latestRunId,
        assistantId,
        model,
        instructions,
        sharedContext,
        task,
        latestUpdate,
        currentRunStatus,
        latestRunStatus,
        createdAt,
        lastActivityAt,
        closedAt,
        assignment,
        currentRunStatusDetail,
        latestRunStatusDetail,
        parentConversationId,
        reports.map { SubagentProgressReport(it.id, it.subagentId, it.childRunId, it.parentRunId, it.sequence, it.message, it.createdAt) },
        name,
    )

private fun RunDto.toModel(): Run =
    Run(
        id = id,
        conversationId = conversationId,
        status = RunStatus.entries.firstOrNull { it.name.equals(status, ignoreCase = true) } ?: RunStatus.UNKNOWN,
        resultMessageId = resultMessageId,
        errorMessage = errorMessage,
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
