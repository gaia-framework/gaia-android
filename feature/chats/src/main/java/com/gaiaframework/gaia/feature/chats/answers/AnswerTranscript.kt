package com.gaiaframework.gaia.feature.chats.answers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.gaiaframework.gaia.feature.chats.ChatTimelineRow
import com.gaiaframework.gaia.feature.chats.ChatsAction
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.canAddAnswerDraft

internal data class AnswerActions(
    val addDraft: ((String) -> Unit)? = null,
    val review: ((String) -> Unit)? = null,
    val jump: (String) -> Unit = {},
)

internal val LocalAnswerActions = staticCompositionLocalOf { AnswerActions() }

internal class AnswerTranscript(
    rows: List<ChatTimelineRow>,
    conversation: String?,
) {
    val slots = mutableMapOf<String, Map<Int, AnswerSlot>>()
    val newer = mutableMapOf<String, String>()
    val keys = mutableMapOf<String, String>()

    init {
        var previous = emptyList<Part>()
        rows.forEach { row ->
            val message = row.message
            val answers = message.answerSlots(conversation, previous)
            if (answers.isNotEmpty()) {
                slots[message.id] = answers
                keys[message.id] = row.key
            }
            answers.values.filterIsInstance<AnswerSlot.Ready>().forEach { entry ->
                entry.surface.previous
                    .firstOrNull()
                    ?.key
                    ?.messageId
                    ?.let { newer[it] = message.id }
                previous = entry.surface.parts
            }
        }
    }
}

internal val LocalTranscript = staticCompositionLocalOf<AnswerTranscript?> { null }

@Composable
internal fun AnswerAt(
    message: String?,
    index: Int,
) {
    val transcript = LocalTranscript.current ?: return
    when (val slot = transcript.slots[message]?.get(index)) {
        is AnswerSlot.Ready -> AnswerCard(requireNotNull(transcript.keys[message]), slot.surface, transcript.newer[message])
        AnswerSlot.Overflow -> Hint("Additional interactive content exceeds the display limit.")
        AnswerSlot.Unavailable -> Hint("This interactive answer is unavailable.")
        else -> Unit
    }
}

internal fun ChatsUiState.answerActions(
    onAction: (ChatsAction) -> Unit,
    jump: (String) -> Unit,
): AnswerActions {
    val conversation = selectedConversationId ?: return AnswerActions(jump = jump)
    return AnswerActions(
        addDraft = if (canAddAnswerDraft) ({ onAction(ChatsAction.AddAnswerDraft(conversation, it)) }) else null,
        review =
            if (canAddAnswerDraft) {
                { onAction(ChatsAction.SelectConversation(it)) }
            } else {
                null
            },
        jump = jump,
    )
}
