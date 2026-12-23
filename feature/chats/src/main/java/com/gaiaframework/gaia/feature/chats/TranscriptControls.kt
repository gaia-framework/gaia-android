package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.ui.ChatTimelineObserver
import com.gaiaframework.gaia.core.ui.ChatTimelinePosition
import com.gaiaframework.gaia.core.ui.LocalChatContentInteraction
import com.gaiaframework.gaia.core.ui.SourcePreviewSheet

@Composable
internal fun rememberTimeline(state: ChatsUiState): List<ChatTimelineRow> {
    val savedRows = remember(state.messages, state.presentationAliases) { state.persistedRows() }
    return remember(
        savedRows,
        state.streamedContent,
        state.streamedWebSources,
        state.streamedSources,
        state.window.atLatest,
        state.pendingTriggerId,
        state.conversations,
        state.fresh,
        state.presentationRunId,
        state.activeRunId,
        state.resultMessageId,
    ) { state.timeline(savedRows) }
}

@Composable
internal fun ChatSourcePreview(
    state: ChatsUiState,
    callActive: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    if (state.fresh == false) {
        state.preview?.let { preview ->
            val open = if (callActive || state.isSending) null else ({ onAction(ChatsAction.OpenSource) })
            SourcePreviewSheet(preview, { onAction(ChatsAction.Preview()) }, open)
        }
    }
}

internal fun ChatTimelinePosition.offsetForWindow(
    offset: Int,
    observer: ChatTimelineObserver?,
) = copy(anchorIndex = anchorIndex?.plus(offset), observer = observer)

internal fun LazyListScope.pageFooter(
    window: TranscriptWindow,
    onAction: (ChatsAction) -> Unit,
) {
    if (window.newer != null) pageControl(window, TranscriptDirection.Newer, onAction)
    if (!window.atLatest) item(key = "history:clearance") { Spacer(Modifier.height(72.dp)) }
    if (window.failed == TranscriptDirection.Latest) pageControl(window, TranscriptDirection.Latest, onAction)
}

internal fun ChatsUiState.timelineObserver(
    rows: List<ChatTimelineRow>,
    onAction: (ChatsAction) -> Unit,
): ChatTimelineObserver? {
    val id = selectedConversationId ?: return null
    if (preview != null || conversations.none { it.id == id }) return null
    val incoming = hasNewerMessages
    return ChatTimelineObserver(
        onVisible = { keys ->
            val ids = rows.filter { it.key in keys }.mapTo(linkedSetOf()) { it.message.id }
            if (ids.isNotEmpty()) onAction(ChatsAction.Viewed(id, ids))
        },
        onLatest = if (window.atLatest && !incoming) null else ({ onAction(ChatsAction.Page(TranscriptDirection.Latest)) }),
        newMessages = incoming,
        onNearStart = window.adjacent(TranscriptDirection.Older, onAction),
        onNearEnd = window.adjacent(TranscriptDirection.Newer, onAction),
    )
}

private fun TranscriptWindow.adjacent(
    direction: TranscriptDirection,
    onAction: (ChatsAction) -> Unit,
): (() -> Unit)? {
    val cursor = if (direction == TranscriptDirection.Older) older else newer
    if (cursor == null || loading != null || failed != null) return null
    return { onAction(ChatsAction.Page(direction)) }
}

internal fun LazyListScope.pageControl(
    window: TranscriptWindow,
    direction: TranscriptDirection,
    onAction: (ChatsAction) -> Unit,
) {
    item(key = "history:$direction") {
        val pause = LocalChatContentInteraction.current
        val label =
            when {
                window.loading == direction -> R.string.gaia_chats_loading_messages
                window.failed == direction -> R.string.gaia_chats_retry_messages
                direction == TranscriptDirection.Older -> R.string.gaia_chats_older_messages
                else -> R.string.gaia_chats_newer_messages
            }
        TextButton(
            enabled = window.loading == null,
            onClick = {
                pause()
                onAction(ChatsAction.Page(direction))
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(label)) }
    }
}

internal val ChatsUiState.showIntroduction: Boolean
    get() = !isLoadingMessages && messages.isEmpty() && streamedContent.isEmpty() && window.failed == null

internal fun ChatsUiState.initialPosition(
    rows: List<ChatTimelineRow>,
    latestRequest: Int,
): ChatTimelinePosition {
    val key = sourceMessageId ?: restoreAnchor
    return ChatTimelinePosition(latestRequest + window.latestRequest, key, rows.citedIndex(key))
}
