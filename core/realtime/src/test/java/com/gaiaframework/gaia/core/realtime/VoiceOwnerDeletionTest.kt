package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.model.UserEvent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceOwnerDeletionTest {
    private val session = VoiceSessionState(connection = VoiceConnectionState.ACTIVE, conversationId = "owner")
    private val deletion =
        UserEvent(
            "conversation",
            "conversation.deleted",
            12,
            JsonObject(mapOf("conversationId" to JsonPrimitive("owner"))),
            replayed = false,
        )

    @Test fun remoteDeletionIncludingReplayStopsOnlyTheOwningCall() {
        assertTrue(deletion.deletesVoiceOwner(session))
        assertTrue(deletion.deletesVoiceOwner(session.copy(connection = VoiceConnectionState.CONNECTING)))
        assertTrue(deletion.copy(replayed = true).deletesVoiceOwner(session))
        assertFalse(deletion.deletesVoiceOwner(session.copy(conversationId = "other")))
        assertFalse(deletion.deletesVoiceOwner(session.copy(conversationId = null)))
        assertFalse(deletion.deletesVoiceOwner(session.copy(connection = VoiceConnectionState.IDLE)))
        assertFalse(deletion.deletesVoiceOwner(session.copy(connection = VoiceConnectionState.FAILED)))
    }

    @Test fun updatesAndMalformedEventsCannotEndCapture() {
        assertFalse(deletion.copy(type = "conversation.updated").deletesVoiceOwner(session))
        assertFalse(deletion.copy(family = "notification").deletesVoiceOwner(session))
        assertFalse(deletion.copy(payload = JsonObject(emptyMap())).deletesVoiceOwner(session))
        val numeric = JsonObject(mapOf("conversationId" to JsonPrimitive(12)))
        assertFalse(deletion.copy(payload = numeric).deletesVoiceOwner(session.copy(conversationId = "12")))
    }
}
