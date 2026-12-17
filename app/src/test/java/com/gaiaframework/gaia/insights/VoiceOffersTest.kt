package com.gaiaframework.gaia.insights

import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.VoiceSessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceOffersTest {
    private val response = VoiceCaption("entry", "message", "assistant", "Done.", 1, 0, 0)
    private val state =
        VoiceSessionState(
            live = true,
            connection = VoiceConnectionState.ACTIVE,
            sessionId = "session",
            conversationId = "conversation",
            captions = listOf(response),
        )

    @Test fun onlyIdleLiveCallsCanRequestTheGenericOffer() {
        assertEquals("session", state.idleCall()?.sessionId)
        listOf(
            state.copy(muted = true),
            state.copy(outputMuted = true),
            state.copy(interruptedCaptionId = response.id),
            state.copy(live = false),
            state.copy(connection = VoiceConnectionState.INTERRUPTED),
            state.copy(sessionId = null),
            state.copy(conversationId = null),
            state.copy(recordingActive = true),
            state.copy(pendingText = true),
            state.copy(inputLevel = 0.5f),
            state.copy(outputLevel = 0.5f),
            state.copy(captions = listOf(response.copy(speaker = "user"))),
            state.copy(mode = VoiceSessionMode.Translation),
        ).forEach { assertNull(it.idleCall()) }
    }
}
