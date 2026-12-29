package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent

internal data class SubagentApprovalReceipt(
    val runId: String,
    val requestId: String,
    val approved: Boolean,
    val invocationIds: Set<String>,
    val contentIds: Set<String>,
)

internal fun approvalReceipt(
    recovery: RunRecovery,
    messages: List<ConversationMessage>,
    approved: Boolean,
): SubagentApprovalReceipt {
    val request = checkNotNull(recovery.pendingApproval).approvalRequestId
    val pending =
        (recovery.partialContent + messages.filter { it.runId == recovery.run.id }.flatMap { it.content })
            .filter { it.isPendingRequest(request) }
    return SubagentApprovalReceipt(
        recovery.run.id,
        request,
        approved,
        pending.mapNotNull { it.toolInvocationId?.takeIf(String::isNotBlank) }.toSet(),
        pending.mapNotNull { it.contentItemId?.takeIf(String::isNotBlank) }.toSet(),
    )
}

internal fun RunRecovery.projectApprovalReceipts(receipts: Collection<SubagentApprovalReceipt>): RunRecovery {
    val acknowledged = receipts.any { it.runId == run.id && it.requestId == pendingApproval?.approvalRequestId }
    return copy(
        pendingApproval = pendingApproval.takeUnless { acknowledged },
        partialContent = partialContent.projectApprovalReceipts(run.id, receipts, pendingApproval?.approvalRequestId),
    )
}

internal fun List<RunContent>.projectApprovalReceipts(
    runId: String?,
    receipts: Collection<SubagentApprovalReceipt>,
    currentRequestId: String? = null,
): List<RunContent> =
    map { item ->
        val receipt =
            receipts.firstOrNull {
                it.runId == runId &&
                    item.isPendingRequest(it.requestId) &&
                    (
                        currentRequestId == null ||
                            currentRequestId == it.requestId ||
                            item.pendingApproval?.approvalRequestId == it.requestId
                    ) &&
                    (item.toolInvocationId in it.invocationIds || item.contentItemId in it.contentIds)
            }
        if (receipt == null) item else item.copy(status = if (receipt.approved) "approved" else "rejected", pendingApproval = null)
    }

private fun RunContent.isPendingRequest(requestId: String): Boolean {
    val approval = pendingApproval
    return type == "tool_invocation" &&
        status == "requires_approval" &&
        (approval == null || approval.approvalRequestId == requestId)
}

/** Only the exact selected current/latest Run can supersede an older worker overview. */
internal fun Subagent.withRecoveredActivity(recovery: RunRecovery?): Subagent {
    if (recovery == null || recovery.run.id != (currentRunId ?: latestRunId) || recovery.run.conversationId != conversationId) return this
    val (status, detail) = recovery.activityStatus()
    return if (currentRunId != null) {
        copy(currentRunStatus = status, currentRunStatusDetail = detail)
    } else {
        copy(latestRunStatus = status, latestRunStatusDetail = detail)
    }
}

private fun RunRecovery.activityStatus(): Pair<String, String?> {
    val pending = pendingApproval != null
    val status =
        if (run.status == RunStatus.WAITING_FOR_APPROVAL && !pending) {
            "running"
        } else {
            run.status.name
                .lowercase()
        }
    val detail =
        when {
            pending && status in setOf("running", "waiting_for_approval") -> "waiting_for_approval"
            statusDetail == "waiting_for_approval" -> null
            else -> statusDetail
        }
    return status to detail
}

internal fun SubagentsUiState.withAcknowledgedApproval(receipts: Collection<SubagentApprovalReceipt>): SubagentsUiState {
    val observed = recovery?.projectApprovalReceipts(receipts)
    val children = workers.map { it.withRecoveredActivity(observed) }
    return copy(
        recovery = observed,
        workers = children,
        taskGroups = taskGroups.map { if (it.parent.id == parentRunId) it.copy(workers = children) else it },
        messages = messages.withApprovalProjection(recovery, receipts),
        actionRecoveryRequired = true,
    )
}

internal fun List<ConversationMessage>.withApprovalProjection(
    recovery: RunRecovery?,
    receipts: Collection<SubagentApprovalReceipt>,
) = map { message ->
    val request = recovery?.pendingApproval?.approvalRequestId?.takeIf { message.runId == recovery.run.id }
    message.copy(content = message.content.projectApprovalReceipts(message.runId, receipts, request))
}

internal fun List<SubagentTaskGroup>.withRecoveredActivities(
    parentId: String?,
    children: List<Subagent>,
    activity: Map<String, RunRecovery?>,
): List<SubagentTaskGroup> =
    map { group ->
        val observed = if (group.parent.id == parentId) children else group.workers.map { it.withRecoveredActivity(activity[it.id]) }
        val unavailable = group.workers.any { it.id in activity && activity[it.id] == null }
        group.copy(workers = observed, error = group.error ?: "Some approval activity is unavailable. Reconnecting…".takeIf { unavailable })
    }
