package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.features.VerifiedDeskSchedules
import com.gaiaframework.gaia.core.model.RunContentReconciliation
import com.gaiaframework.gaia.core.model.RunExecutionPause
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.ui.canReviewSensitiveCalls

internal fun ChatsUiState.withRecoveredRun(snapshot: RunRecovery): ChatsUiState =
    copy(runs = runs.filter { it.conversationId == snapshot.run.conversationId }).withRunMetadata(snapshot.run).copy(
        activeRunId = snapshot.run.id,
        streamedSources = snapshot.conversationSources,
        selectedConversationId = snapshot.run.conversationId,
        delegationEnabled = recoveredDelegation(snapshot.run.conversationId),
        agentTeam = recoveredTeam(snapshot.run.conversationId),
        delegationSaving = delegationSaving && selectedConversationId == snapshot.run.conversationId,
        delegationRecoveryRequired = delegationRecoveryRequired && selectedConversationId == snapshot.run.conversationId,
        streamedContent = snapshot.partialContent.fold(streamedContent, RunContentReconciliation::upsert),
        streamedWebSources =
            snapshot.webSources ?: streamedWebSources.takeIf {
                presentationRunId == snapshot.run.id &&
                    (resultMessageId == null || snapshot.run.resultMessageId == null || resultMessageId == snapshot.run.resultMessageId)
            },
        presentationRunId = presentationRunId ?: snapshot.run.id,
        resultMessageId = snapshot.run.resultMessageId ?: resultMessageId,
        lastSequence = snapshot.latestSequence,
        pendingApproval = snapshot.pendingApproval,
        approvalRecoveryRequired = false,
        runReconnecting = false,
        executionPause = snapshot.executionPause(),
        isSending = snapshot.isAdvancing(),
        errorMessage = snapshot.presentationError(errorMessage.takeUnless { approvalRecoveryRequired }),
        showConversationList = false,
    )

private fun ChatsUiState.recoveredTeam(id: String?): TeamChoice? {
    val current = selectedConversationId == id
    if (current && delegationSaving) return agentTeam
    val saved = conversations.firstOrNull { it.id == id } ?: return agentTeam.takeIf { current }
    return saved.agentTeam.takeIf { saved.delegationEnabled }
}

private fun ChatsUiState.recoveredDelegation(conversationId: String?): Boolean? {
    val sameConversation = selectedConversationId == conversationId
    if (sameConversation && delegationSaving) return delegationEnabled
    return conversations.firstOrNull { it.id == conversationId }?.delegationEnabled
        ?: delegationEnabled.takeIf { sameConversation }
}

internal val ChatsUiState.runWriteBlocked: Boolean
    get() =
        (savingFreshId != null && savingFreshId == selectedConversationId) ||
            delegationSaving ||
            delegationRecoveryRequired ||
            assistantPolicyUnresolved ||
            isSending ||
            activeRunId != null ||
            pendingApproval != null ||
            approvalRecoveryRequired ||
            runDiscoveryPending ||
            runDiscoveryFailed

internal val ChatsUiState.needsRunRecovery: Boolean
    get() =
        runDiscoveryFailed ||
            approvalRecoveryRequired ||
            (activeRunId != null && !isSending && pendingApproval == null && executionPause == null)

internal val ChatsUiState.hasCancellableRun: Boolean
    get() = activeRunId != null || isSending

private fun RunRecovery.executionPause(): RunExecutionPause? = RunExecutionPause.from(run.status, statusDetail ?: run.statusDetail)

private fun RunRecovery.isAdvancing(): Boolean = pendingApproval == null && executionPause() == null

private fun RunRecovery.presentationError(fallback: String?): String? = if (executionPause() != null) null else run.errorMessage ?: fallback

internal fun ChatsUiState.withRunRecoveryRequired(): ChatsUiState =
    copy(
        isSending = false,
        pendingApproval = null,
        approvalRecoveryRequired = true,
        errorMessage = "The run connection was interrupted. Refresh its status before sending again.",
    )

// The observer can replace a request before the rendered card receives its final tap.
internal fun ChatsUiState.approvalTarget(decision: ChatsAction.DecideApproval): Pair<String, String>? {
    if (activeRunId != decision.runId || pendingApproval != decision.reviewed) return null
    return approvalTarget(decision.approved, decision.schedules)
}

internal fun ChatsUiState.approvalTarget(
    approved: Boolean = false,
    schedules: VerifiedDeskSchedules? = null,
): Pair<String, String>? {
    if (approvalSubmitting || approvalRecoveryRequired) return null
    val canApprove = pendingApproval?.canReviewSensitiveCalls(schedules) == true
    val runId = activeRunId ?: return null
    val requestId = pendingApproval?.approvalRequestId ?: return null
    return if (approved && !canApprove) null else runId to requestId
}
