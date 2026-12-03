package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.PendingSubagentOperation
import com.gaiaframework.gaia.core.domain.chat.SubagentOperationKind
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.normalizeSubagentName

internal data class RetriedSubagentAdmission(
    val worker: Subagent? = null,
    val run: Run? = null,
)

internal suspend fun SubagentRepository.retryAdmission(
    pending: PendingSubagentOperation,
    key: String,
): RetriedSubagentAdmission =
    when (pending.kind) {
        SubagentOperationKind.SPAWN ->
            RetriedSubagentAdmission(worker = spawn(pending.targetId, pending.text, pending.assistantId, key, checkNotNull(pending.name)))
        SubagentOperationKind.FOLLOW_UP ->
            RetriedSubagentAdmission(
                run =
                    pending.parentRunId?.let { followUpForParent(pending.targetId, pending.text, key, it) }
                        ?: followUp(pending.targetId, pending.text, key),
            )
    }

internal fun SubagentsUiState.withRetriedAdmission(
    pending: PendingSubagentOperation,
    result: RetriedSubagentAdmission,
): SubagentsUiState {
    var next = this
    result.worker?.takeIf { parentRunId == pending.targetId }?.let { next = next.withAcknowledgedSpawn(it) }
    result.run?.takeIf { selectedId == pending.targetId }?.let { next = next.withAcknowledgedFollowUp(it) }
    return next.copy(
        draft = if (draft.trim() == pending.text) "" else draft,
        nameDraft = if (normalizeSubagentName(nameDraft) == pending.name) "" else nameDraft,
        unconfirmedInstruction = null,
        error = null,
    )
}
