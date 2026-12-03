package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.RunRecovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Paused streams close at approval, so an open preview needs independent canonical reads. */
internal class ChatApprovalObserver {
    private val ownership = MutableStateFlow(ObservationOwnership())

    fun setVisible(visible: Boolean) {
        ownership.update { if (it.visible == visible) it else it.copy(visible = visible, generation = it.generation + 1) }
    }

    fun invalidate() {
        ownership.update { it.copy(generation = it.generation + 1) }
    }

    fun observe(
        scope: CoroutineScope,
        state: StateFlow<ChatsUiState>,
        runs: RunRepository,
        onRecovery: (RunRecovery?) -> Unit,
    ) {
        scope.launch {
            combine(state, ownership, ::observationTarget)
                .distinctUntilChanged()
                .collectLatest { target ->
                    if (target == null) return@collectLatest
                    while (true) {
                        delay(REFRESH_INTERVAL_MILLIS)
                        val snapshot =
                            runCatching {
                                runs.recovery(target.runId).also {
                                    require(it.run.id == target.runId && it.run.conversationId == target.conversationId)
                                }
                            }.getOrElse { error ->
                                if (error is CancellationException) throw error
                                null
                            }
                        currentCoroutineContext().ensureActive()
                        if (target != observationTarget(state.value, ownership.value)) return@collectLatest
                        onRecovery(snapshot)
                    }
                }
        }
    }

    private companion object {
        const val REFRESH_INTERVAL_MILLIS = 5_000L
    }
}

private data class ObservationOwnership(
    val visible: Boolean = false,
    val generation: Long = 0,
)

private data class ApprovalObservationTarget(
    val generation: Long,
    val conversationId: String,
    val runId: String,
    val approval: PendingRunApproval,
)

private fun observationTarget(
    state: ChatsUiState,
    owner: ObservationOwnership,
): ApprovalObservationTarget? {
    if (!owner.visible || state.showConversationList || state.runDiscoveryPending) return null
    val (runId, _) = state.approvalTarget() ?: return null
    val conversationId = state.selectedConversationId ?: return null
    return state.pendingApproval?.let { ApprovalObservationTarget(owner.generation, conversationId, runId, it) }
}
