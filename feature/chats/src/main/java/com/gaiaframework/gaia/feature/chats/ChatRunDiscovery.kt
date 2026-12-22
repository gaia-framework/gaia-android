package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.RunRecovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update

internal fun RunRecovery.matches(lookup: PendingRunLookup?): Boolean {
    val expected = lookup?.expectedConversationId ?: return true
    if (run.conversationId == expected) return true
    check(!lookup.requiresConversationMatch) { "The saved run cannot verify this conversation's status. Retry its status lookup." }
    return false
}

internal data class RunStreamResult(
    val terminal: Boolean,
    val interrupted: Boolean,
)

internal suspend fun Flow<RunEvent>.observeRunEvents(
    state: MutableStateFlow<ChatsUiState>,
    experience: ChatExperience? = null,
    isCurrent: () -> Boolean,
): RunStreamResult {
    var terminal = false
    val interrupted =
        takeWhile { event ->
            if (!isCurrent()) return@takeWhile false
            if (ChatRunEventReducer.alreadyReceived(state.value, event)) return@takeWhile true
            val active = state.value.activeRunId
            state.update { ChatRunEventReducer.reduce(it, event) }
            if (active != null && experience != null) {
                experience.resumed(active, event.name)
                if (event.name == "approval.required") {
                    experience.approvalReceived(active, state.value.pendingApproval?.approvalRequestId)
                }
            }
            terminal = event.isTerminal
            !event.isExecutionPaused && !terminal
        }.collectOrReportInterruption()
    return RunStreamResult(terminal, interrupted)
}

internal suspend fun discoverPendingRun(
    runs: RunRepository,
    mutableState: MutableStateFlow<ChatsUiState>,
    expectedConversationId: String?,
    isCurrent: () -> Boolean,
    recover: suspend (PendingRunLookup) -> Unit,
) {
    try {
        runCatching {
            val lookup = runs.pendingRunForConversation(expectedConversationId) ?: return@runCatching
            currentCoroutineContext().ensureActive()
            if (!isCurrent() || mutableState.value.isolatedDraft) return@runCatching
            recover(lookup)
        }.onFailure { error ->
            if (error is CancellationException) throw error
            if (isCurrent()) {
                mutableState.showError(error, "The pending run could not recover. Refresh its status before sending.")
                mutableState.update { it.copy(runDiscoveryFailed = true) }
            }
        }
    } finally {
        if (isCurrent()) {
            mutableState.update { it.copy(runDiscoveryPending = false) }
        }
    }
}

/** Selected conversations discover canonical work; local restoration remains available offline. */
internal data class PendingRunLookup(
    val runId: String,
    val expectedConversationId: String? = null,
    val requiresConversationMatch: Boolean = false,
)

private suspend fun RunRepository.pendingRunForConversation(conversationId: String?): PendingRunLookup? {
    val local = pendingRunId()?.let { PendingRunLookup(it, conversationId) }
    if (conversationId == null) return local
    return runCatching { pendingRunId(conversationId) }.fold(
        { id -> id?.let { PendingRunLookup(it, conversationId) } ?: local },
        { error ->
            if (error is CancellationException) throw error
            local?.copy(requiresConversationMatch = true) ?: throw error
        },
    )
}

/** A disconnected reader is recovered by status GET; cancellation still belongs to its owner. */
private suspend fun Flow<RunEvent>.collectOrReportInterruption(): Boolean =
    try {
        collect()
        false
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        true
    }

/** A lost terminal event must not leave controls blocked after status polling confirms settlement. */
internal suspend fun Flow<ChatsUiState>.observeTerminalRunRecovery(recover: suspend (String) -> Unit) {
    map { state ->
        state.activeRunId?.takeIf { id ->
            (state.needsRunRecovery || state.executionPause != null) &&
                !state.showConversationList &&
                state.runs.any { it.id == id && it.conversationId == state.selectedConversationId && it.isTerminal }
        }
    }.distinctUntilChanged().collectLatest { id ->
        // One canonical read per disagreement. A failed read keeps the explicit recovery action.
        if (id != null) recover(id)
    }
}

internal fun ChatsUiState.matchesRecoveryOwner(
    activeRun: String?,
    requestedGeneration: Long,
    currentGeneration: Long,
): Boolean = activeRunId == activeRun && requestedGeneration == currentGeneration
