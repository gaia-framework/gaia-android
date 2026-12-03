package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.model.ChatDraft
import kotlinx.coroutines.CancellationException

internal val ChatsUiState.hasDraftContent: Boolean
    get() = draft.isNotBlank() || attachments.isNotEmpty() || savedImages.isNotEmpty()

internal suspend fun ChatDraftStore.clearSentDraft(
    snapshot: ChatsUiState,
    onFailure: () -> Unit,
) {
    if (snapshot.isolatedDraft) return
    val text = if (snapshot.savedImages.isEmpty() && snapshot.attachments.isEmpty()) snapshot.draft else ""
    runCatching { clearIfMatches(ChatDraft(snapshot.selectedConversationId, text)) }.onFailure {
        if (it is CancellationException) throw it
        onFailure()
    }
}
