package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.model.ConversationSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class ChatDelegationUpdater(
    private val conversations: ConversationRepository,
) {
    private val pending = mutableMapOf<String, Boolean>()
    private val uncertain = mutableSetOf<String>()
    private val recovering = mutableSetOf<String>()
    private val settled = mutableMapOf<String, Pair<Boolean, Long>>()
    var revision: Long = 0
        private set

    fun restore(state: ChatsUiState): ChatsUiState {
        val id = state.selectedConversationId ?: return state
        val enabled = pending[id] ?: return state
        return state.copy(delegationSaving = true, delegationEnabled = enabled, delegationRecoveryRequired = id in uncertain)
    }

    fun reconcile(
        values: List<ConversationSummary>,
        observedRevision: Long,
    ): List<ConversationSummary> =
        values.map { summary ->
            val enabled = pending[summary.id] ?: settled[summary.id]?.takeIf { it.second > observedRevision }?.first
            if (enabled == null) summary else summary.copy(delegationEnabled = enabled)
        }

    fun update(
        scope: CoroutineScope,
        state: MutableStateFlow<ChatsUiState>,
        enabled: Boolean,
    ) {
        val id = state.value.selectedConversationId ?: return
        if (pending.containsKey(id)) return
        pending[id] = enabled
        revision += 1
        scope.launch {
            runCatching { conversations.updateDelegation(id, enabled) }
                .onSuccess { finish(state, id, enabled, enabled, null) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    uncertain += id
                    recoverPolicy(state, id)
                }
        }
    }

    fun recover(
        scope: CoroutineScope,
        state: MutableStateFlow<ChatsUiState>,
    ) {
        val id = state.value.selectedConversationId?.takeIf { it in uncertain } ?: return
        scope.launch { recoverPolicy(state, id) }
    }

    private suspend fun recoverPolicy(
        state: MutableStateFlow<ChatsUiState>,
        id: String,
    ) {
        if (!recovering.add(id)) return
        state.update { if (it.selectedConversationId == id) it.copy(delegationRecoveryRequired = true) else it }
        try {
            runCatching { conversations.conversation(id).also { check(it.id == id) { "Conversation policy identity changed." } } }
                .onSuccess { canonical ->
                    finish(
                        state,
                        id,
                        pending.getValue(id),
                        canonical.delegationEnabled,
                        "Loaded the saved delegation permission after an uncertain save.",
                    )
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    state.update {
                        if (it.selectedConversationId == id) {
                            it.copy(
                                delegationRecoveryRequired = true,
                                errorMessage = "Delegation permission could not be confirmed. Recover the saved settings before sending.",
                            )
                        } else {
                            it
                        }
                    }
                }
        } finally {
            recovering.remove(id)
        }
    }

    private fun finish(
        state: MutableStateFlow<ChatsUiState>,
        id: String,
        submitted: Boolean,
        enabled: Boolean,
        error: String?,
    ) {
        pending.remove(id)
        uncertain.remove(id)
        revision += 1
        settled[id] = enabled to revision
        state.update { current ->
            val updated =
                current.copy(
                    conversations =
                        current.conversations.map {
                            if (it.id == id) it.copy(delegationEnabled = enabled) else it
                        },
                )
            if (current.selectedConversationId == id && current.delegationSaving && current.delegationEnabled == submitted) {
                updated.copy(
                    delegationSaving = false,
                    delegationRecoveryRequired = false,
                    delegationEnabled = enabled,
                    errorMessage = error ?: current.errorMessage,
                )
            } else {
                updated
            }
        }
    }
}
