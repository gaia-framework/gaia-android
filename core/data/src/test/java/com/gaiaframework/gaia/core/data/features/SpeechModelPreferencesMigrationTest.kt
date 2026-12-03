package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.data.store.GaiaStateSerializer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechModelPreferencesMigrationTest {
    @Test
    fun `legacy serialized speech preferences survive the distinct field allocation`() =
        runBlocking {
            // Field 29 has the same string-map wire shape as the old TTS preview builds.
            val legacyBytes =
                GaiaState
                    .newBuilder()
                    .putPendingVoiceApprovalDecisions("google", "google/gemini-3.8-flash-tts")
                    .setDefaultVoice("Kore")
                    .build()
                    .toByteArray()
            val loaded = GaiaStateSerializer.readFrom(legacyBytes.inputStream())

            assertTrue(SpeechModelPreferencesMigration.shouldMigrate(loaded))
            val migrated = SpeechModelPreferencesMigration.migrate(loaded)

            assertEquals(29, GaiaState.PENDING_VOICE_APPROVAL_DECISIONS_FIELD_NUMBER)
            assertEquals(30, GaiaState.TTS_MODELS_BY_PROVIDER_FIELD_NUMBER)
            assertEquals("google/gemini-3.8-flash-tts", migrated.ttsModelsByProviderMap["google"])
            assertEquals("Kore", migrated.defaultVoice)
            assertEquals(0, migrated.pendingVoiceApprovalDecisionsCount)
            assertFalse(SpeechModelPreferencesMigration.shouldMigrate(migrated))
        }

    @Test
    fun `new preferences take precedence over legacy speech preferences`() =
        runBlocking {
            val state =
                GaiaState
                    .newBuilder()
                    .putPendingVoiceApprovalDecisions("google", "google/gemini-3.8-flash-lite-tts")
                    .putPendingVoiceApprovalDecisions("custom", "legacy-custom-model")
                    .putTtsModelsByProvider("google", "google/gemini-3.8-flash-tts")
                    .build()

            val migrated = SpeechModelPreferencesMigration.migrate(state)

            assertEquals("google/gemini-3.8-flash-tts", migrated.ttsModelsByProviderMap["google"])
            assertEquals("legacy-custom-model", migrated.ttsModelsByProviderMap["custom"])
        }

    @Test
    fun `shared serialization preserves actual approval decisions without speech migration`() =
        runBlocking {
            val decisions =
                GaiaState
                    .newBuilder()
                    .putPendingVoiceApprovalDecisions("run-id", "approval-id")
                    .build()

            val loaded = GaiaStateSerializer.readFrom(decisions.toByteArray().inputStream())

            assertEquals("approval-id", loaded.pendingVoiceApprovalDecisionsMap["run-id"])
            assertEquals(0, loaded.ttsModelsByProviderCount)
        }
}
