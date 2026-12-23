package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal suspend fun updateChatFresh(
    repository: ConversationRepository,
    state: MutableStateFlow<ChatsUiState>,
    id: String,
    fresh: Boolean,
) {
    try {
        repository.updateFresh(id, fresh)
        applyFresh(state, id, fresh)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        recoverFresh(repository, state, id, fresh)
    } finally {
        state.update { it.copy(savingFreshId = null) }
    }
}

private suspend fun recoverFresh(
    repository: ConversationRepository,
    state: MutableStateFlow<ChatsUiState>,
    id: String,
    requested: Boolean,
) {
    val actual =
        try {
            val saved = repository.conversation(id)
            check(saved.id == id)
            saved.fresh
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    applyFresh(state, id, actual)
    if (actual != requested) {
        state.update {
            if (it.selectedConversationId != id) {
                it
            } else {
                it.copy(errorMessage = "Could not confirm the Fresh chat setting.")
            }
        }
    }
}

private fun applyFresh(
    state: MutableStateFlow<ChatsUiState>,
    id: String,
    fresh: Boolean?,
) {
    state.update { current ->
        current.copy(
            conversations = current.conversations.map { if (it.id == id) it.copy(fresh = fresh) else it },
            fresh = if (current.selectedConversationId == id) fresh else current.fresh,
            preview =
                current.preview?.takeUnless {
                    fresh != false && (id == current.selectedConversationId || id == it.source.conversationId)
                },
        )
    }
}

internal fun reduceChatFresh(
    state: ChatsUiState,
    fresh: Boolean?,
): ChatReduction {
    val id = state.selectedConversationId ?: return ChatReduction(state.copy(fresh = fresh))
    if (state.savingFreshId != null || fresh == null || fresh == state.fresh) return ChatReduction(state)
    return ChatReduction(state.copy(savingFreshId = id), ChatCommand.Remote.SetFresh(id, fresh))
}
