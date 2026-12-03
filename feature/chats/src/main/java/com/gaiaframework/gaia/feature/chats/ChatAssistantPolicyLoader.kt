package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class ChatAssistantPolicyLoader(
    private val assistants: AssistantRepository,
) {
    private var generation = 0L

    fun load(
        scope: CoroutineScope,
        state: MutableStateFlow<ChatsUiState>,
        id: String?,
    ) {
        val owner = ++generation
        state.update { it.copy(assistantDelegationEnabled = null, assistantPolicyLoading = id != null, errorMessage = null) }
        if (id == null) return
        scope.launch {
            runCatching { assistants.assistant(id).also { check(it.id == id) { "Assistant identity changed." } } }
                .onSuccess { assistant ->
                    if (current(state.value, id, owner)) {
                        state.update {
                            it.copy(
                                assistants = it.assistants.filterNot { item -> item.id == id } + assistant,
                                assistantDelegationEnabled = assistant.delegationEnabled,
                                assistantPolicyLoading = false,
                            )
                        }
                    }
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    if (current(state.value, id, owner)) {
                        state.update {
                            it.copy(
                                assistantPolicyLoading = false,
                                errorMessage = "Assistant settings could not be loaded. Retry before starting this chat.",
                            )
                        }
                    }
                }
        }
    }

    private fun current(
        state: ChatsUiState,
        id: String,
        owner: Long,
    ): Boolean = generation == owner && state.selectedConversationId == null && state.selectedAssistantId == id
}

internal val ChatsUiState.assistantPolicyUnresolved: Boolean
    get() = selectedConversationId == null && selectedAssistantId != null && assistantDelegationEnabled == null
