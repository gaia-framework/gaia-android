package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ChatDraft
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatSpeechActionReducerTest {
    @Test
    fun `message speech actions produce typed commands`() {
        val state = ChatsUiState()

        val speak = ChatActionReducer.reduce(state, ChatsAction.SpeakMessage("message-1"), ChatDraft(null, ""))
        val stop = ChatActionReducer.reduce(state, ChatsAction.StopSpeech, ChatDraft(null, ""))

        assertEquals(ChatCommand.Remote.SpeakMessage("message-1"), speak.command)
        assertEquals(ChatCommand.Remote.StopSpeech, stop.command)
    }
}
