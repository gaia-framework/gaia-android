package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

internal fun List<ChatTimelineRow>.citedIndex(messageId: String?): Int? =
    messageId?.let { id -> indexOfFirst { it.message.id == id }.takeIf { it >= 0 } }

internal fun LazyListScope.missingCitation(
    state: ChatsUiState,
    index: Int?,
) {
    if (state.sourceMessageId != null && !state.isLoadingMessages && index == null) {
        item { Text("The cited message is unavailable in this conversation.") }
    }
}

@Composable
internal fun CitationLabel(
    sourceId: String?,
    id: String,
) {
    if (id == sourceId) Text("Cited source message", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}
