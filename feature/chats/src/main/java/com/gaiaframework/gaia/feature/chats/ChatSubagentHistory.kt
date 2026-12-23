package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.RunRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class ChatSubagentHistory(
    private val runs: RunRepository,
) {
    fun load(
        scope: CoroutineScope,
        state: MutableStateFlow<ChatsUiState>,
        conversation: String,
        isCurrent: () -> Boolean,
    ) {
        scope.launch {
            runCatching {
                runs.subagentParents(conversation).also { parents ->
                    require(parents.all { it.conversationId == conversation }) { "Parent task ownership changed" }
                }
            }.onSuccess { parents ->
                if (isCurrent()) {
                    state.update {
                        it.copy(
                            subagentParentByResult =
                                parents
                                    .mapNotNull { parent ->
                                        parent.resultMessageId?.let { it to parent.id }
                                    }.toMap(),
                            delegatedParentIds = parents.map { it.id }.toSet(),
                            subagentHistoryError = null,
                        )
                    }
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                if (isCurrent()) state.update { it.copy(subagentHistoryError = "Subagent history is unavailable. Retry chat to recover.") }
            }
        }
    }
}

internal fun ChatsUiState.unanchoredSubagentParents(
    acceptedVoiceParents: Set<String> = emptySet(),
    rows: List<ChatTimelineRow> = timeline(),
): List<String> {
    val anchored = rows.mapNotNull { subagentParent(it.message) }.toSet()
    val activeTeam = activeRunId.takeIf { effectiveTeam != null }
    return (delegatedParentIds + acceptedVoiceParents + listOfNotNull(activeTeam)).distinct().filterNot { it in anchored }
}
