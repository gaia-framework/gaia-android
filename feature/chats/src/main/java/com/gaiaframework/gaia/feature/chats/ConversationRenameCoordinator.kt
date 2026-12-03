package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Owns one naming request; message loading, sending and the composer remain independent. */
internal class ConversationRenameCoordinator(
    private val repository: ConversationRepository,
) {
    fun rename(
        scope: CoroutineScope,
        state: MutableStateFlow<ChatsUiState>,
        invalidateList: () -> Unit,
    ) {
        val draft = state.value.rename ?: return
        if (draft.busy) return
        val title = draft.title.trim()
        if (title.isEmpty() || title.length > MAX_CONVERSATION_TITLE_LENGTH) {
            state.update { it.copy(rename = draft.copy(error = "Enter a title between 1 and 200 characters.")) }
            return
        }
        state.update { it.copy(rename = draft.copy(busy = true, error = null)) }
        scope.launch {
            try {
                repository.rename(draft.id, title)
                invalidateList()
                state.update { current ->
                    current.copy(
                        conversations = current.conversations.map { if (it.id == draft.id) it.copy(title = title) else it },
                        isLoading = false,
                        rename = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.update {
                    it.copy(
                        rename = draft.copy(error = "The title could not be saved. Check the conversation before trying again."),
                    )
                }
            }
        }
    }
}
