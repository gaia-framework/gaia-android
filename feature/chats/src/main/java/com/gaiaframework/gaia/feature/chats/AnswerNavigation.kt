package com.gaiaframework.gaia.feature.chats

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.ui.ChatTimelinePosition

internal class AnswerNavigation {
    private var messageId by mutableStateOf<String?>(null)
    private var request by mutableIntStateOf(0)

    fun jump(id: String) {
        messageId = id
        request++
    }

    fun position(
        rows: List<ChatTimelineRow>,
        fallback: ChatTimelinePosition,
    ): ChatTimelinePosition {
        val id = messageId ?: return fallback
        val index = rows.citedIndex(id) ?: return fallback
        // Repeated taps after manually scrolling back must focus the same revision again.
        return ChatTimelinePosition(fallback.latestRequest, "answer:$request:$id", index)
    }
}
