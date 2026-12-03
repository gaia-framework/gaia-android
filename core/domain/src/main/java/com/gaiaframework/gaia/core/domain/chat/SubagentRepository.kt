package com.gaiaframework.gaia.core.domain.chat

import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentPage
import com.gaiaframework.gaia.core.model.SubagentRunPage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface SubagentRepository {
    val authorizationScope: Flow<String?> get() = flowOf("fixture")

    fun pendingOperation(): PendingSubagentOperation? = null

    suspend fun spawn(
        parentRunId: String,
        task: String,
        assistantId: String?,
        idempotencyKey: String,
        name: String,
    ): Subagent

    suspend fun list(
        parentRunId: String,
        cursor: String? = null,
    ): SubagentPage

    suspend fun get(id: String): Subagent

    suspend fun runs(
        id: String,
        cursor: String? = null,
    ): SubagentRunPage

    suspend fun followUp(
        id: String,
        text: String,
        idempotencyKey: String,
    ): Run

    suspend fun followUpForParent(
        id: String,
        text: String,
        idempotencyKey: String,
        parentRunId: String,
    ): Run = followUp(id, text, idempotencyKey)

    suspend fun close(id: String): Subagent
}

enum class SubagentOperationKind { SPAWN, FOLLOW_UP }

data class PendingSubagentOperation(
    val kind: SubagentOperationKind,
    val targetId: String,
    val text: String,
    val assistantId: String? = null,
    val idempotencyKey: String? = null,
    val parentRunId: String? = null,
    val name: String? = null,
)
