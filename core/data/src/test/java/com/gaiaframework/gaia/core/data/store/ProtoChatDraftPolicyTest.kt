package com.gaiaframework.gaia.core.data.store

import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.model.ChatDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ProtoChatDraftPolicyTest {
    @Test fun `sent draft is cleared only when the atomic stored value still matches`() {
        val state =
            GaiaState
                .newBuilder()
                .setDraftConversationId("chat")
                .setDraftText("sent")
                .setSchemaVersion(3)
                .build()
        val cleared = state.clearingDraftIfMatches(ChatDraft("chat", "sent"))
        assertEquals("", cleared.draftText)
        assertEquals("", cleared.draftConversationId)
        assertEquals(3, cleared.schemaVersion)
    }

    @Test fun `newer text or another selected chat cannot be erased by stale completion`() {
        val state =
            GaiaState
                .newBuilder()
                .setDraftConversationId("new-chat")
                .setDraftText("new text")
                .build()
        assertSame(state, state.clearingDraftIfMatches(ChatDraft("old-chat", "new text")))
        assertSame(state, state.clearingDraftIfMatches(ChatDraft("new-chat", "old text")))
    }
}
