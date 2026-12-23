package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.normalizeSubagentName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal val SubagentsUiState.selectedWorker
    get() = workers.firstOrNull { it.id == selectedId }

internal val SubagentsUiState.noConversationWorkers
    get() = workers.isEmpty() && taskGroups.all { it.workers.isEmpty() }

internal val SubagentsUiState.reviewingHistoricalAssignment
    get() = historySelection && selectedRunId != selectedWorker?.currentRunId

internal fun SubagentsUiState.selectingParent(id: String) =
    SubagentsUiState(
        parents = parents,
        taskGroups = taskGroups,
        parentRunId = id,
        focusedParentRunId = focusedParentRunId,
        conversationOverview = conversationOverview,
        draft = draft,
        nameDraft = nameDraft,
        unconfirmedInstruction = unconfirmedInstruction,
    )

internal fun SubagentsUiState.preferredParentChanged(
    incoming: String?,
    previous: String?,
): Boolean = incoming != null && incoming != previous && incoming != parentRunId

internal val SubagentsUiState.actionsAvailable: Boolean
    get() = !busy && !actionRecoveryRequired

internal val SubagentsUiState.activeDelegatedParentId: String?
    get() =
        activeParent
            ?.takeIf { it.status in ACTIVE_PARENT_STATUSES && it.subagentId == null }
            ?.id
            ?.takeUnless { id -> taskGroups.any { it.parent.id == id && it.teamMode } }

internal val SubagentsUiState.canSubmitInstruction: Boolean
    get() =
        actionsAvailable &&
            !loading &&
            unconfirmedInstruction == null &&
            !reviewingHistoricalAssignment &&
            activeDelegatedParentId != null &&
            (selectedId == null || selectedWorker?.state == "open")

internal val SubagentsUiState.canActOnCurrentWorker: Boolean
    get() = actionsAvailable && selectedWorker?.state == "open"

internal val SubagentsUiState.canSendInstruction: Boolean
    get() = canSubmitInstruction && draft.isNotBlank() && (selectedId != null || validSubagentName(nameDraft))

internal fun validSubagentName(name: String): Boolean =
    normalizeSubagentName(name).let { it.isNotEmpty() && it.length <= 80 && !NAME_LINE_BREAK.containsMatchIn(it) }

private val NAME_LINE_BREAK = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}]")

internal val SubagentsUiState.currentApproval
    get() =
        recovery?.pendingApproval?.takeIf {
            canActOnCurrentWorker && !reviewingHistoricalAssignment && selectedWorker?.currentRunId == recovery.run.id
        }

internal fun MutableStateFlow<SubagentsUiState>.requireActionRecovery(isCurrent: Boolean) {
    if (isCurrent) update { it.awaitActionRecovery() }
}

internal fun SubagentsUiState.withAcknowledgedFollowUp(run: Run): SubagentsUiState =
    awaitActionRecovery().copy(runs = runs.filterNot { it.id == run.id } + run)

internal fun SubagentsUiState.withAcknowledgedSpawn(worker: Subagent): SubagentsUiState =
    copy(
        selectedId = worker.id,
        workers = workers.filterNot { it.id == worker.id } + worker.retainingKnownContext(workers.firstOrNull { it.id == worker.id }),
    )

private fun SubagentsUiState.awaitActionRecovery(): SubagentsUiState =
    copy(actionRecoveryRequired = true, recovery = recovery?.copy(pendingApproval = null))

private val ACTIVE_PARENT_STATUSES =
    setOf(
        RunStatus.QUEUED,
        RunStatus.RUNNING,
        RunStatus.WAITING_FOR_APPROVAL,
        RunStatus.WAITING_FOR_SUBAGENTS,
    )

internal fun SubagentsUiState.hasFocusedAssignment(workerId: String?): Boolean =
    workerId != null &&
        focusedParentRunId != null &&
        taskGroups.any { group -> group.parent.id == focusedParentRunId && group.workers.any { it.id == workerId } }

internal val SubagentsUiState.isTeam: Boolean
    get() = taskGroups.any { it.parent.id == parentRunId && it.teamMode }

internal val SubagentsUiState.showInstructionComposer: Boolean
    get() = parentRunId != null && !isTeam

internal val SubagentsUiState.inspectorTitle: String
    get() = if (isTeam) "Agent Team" else "Subagents"

internal val SubagentsUiState.teamHistoryAssignment: String?
    get() = selectedRunId.takeIf { historySelection && isTeam }
