package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.data.proto.GaiaState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SpeechModelPreferencesTest {
    @Test
    fun `provider default clears only its preference and survives serialization`() {
        val state =
            GaiaState
                .newBuilder()
                .putTtsModelsByProvider("google", "google/gemini-3.8-flash-tts")
                .putTtsModelsByProvider("other", "other/model")
                .putPendingVoiceApprovalDecisions("run", "approval")
                .setDefaultVoice("Kore")
                .build()

        val updated = GaiaState.parseFrom(state.withSpeechModelPreference("google", "").toByteArray())

        assertFalse(updated.ttsModelsByProviderMap.containsKey("google"))
        assertEquals("other/model", updated.ttsModelsByProviderMap["other"])
        assertEquals("approval", updated.pendingVoiceApprovalDecisionsMap["run"])
        assertEquals("Kore", updated.defaultVoice)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `blank providers cannot persist model preferences`() {
        GaiaState.getDefaultInstance().withSpeechModelPreference("", "model")
    }
}
