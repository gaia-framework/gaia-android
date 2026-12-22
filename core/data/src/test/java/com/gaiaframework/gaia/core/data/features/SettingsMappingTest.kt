package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.InteractiveMode
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsMappingTest {
    @Test fun interactiveModeIsScopedAndDoesNotLeakIntoOrdinaryTools() {
        val settings =
            AppSettings(
                selectedToolFunctions = listOf(" present_ui ", "interactiveAnswers", "calculate"),
                interactiveMode = InteractiveMode.Automatic,
            )
        val saved = GaiaState.getDefaultInstance().withSettings(settings, "first")
        assertEquals(listOf("calculate"), saved.toAppSettings("first").selectedToolFunctions)
        assertEquals(InteractiveMode.Automatic, saved.toAppSettings("first").interactiveMode)
        assertEquals(InteractiveMode.Off, saved.toAppSettings("other").interactiveMode)
        assertEquals(InteractiveMode.Off, saved.toAppSettings("").interactiveMode)
    }

    @Test fun `preferences round trip through protobuf without touching session or draft fields`() {
        val previous =
            GaiaState
                .newBuilder()
                .setAccountId(
                    "fixture-account",
                ).setDraftText("Keep draft")
                .putTtsModelsByProvider("google", "speech-model")
                .build()
        val preferences =
            AppSettings(
                model = "reasoner",
                showRunStatusAndDuration = false,
                providerStreamingEnabled = false,
                selectedToolFunctions = listOf("calculate"),
                reasoningEffortsByModel =
                    mapOf(
                        "reasoner" to "high",
                        "other" to "low",
                    ),
            )
        val encoded = previous.withSettings(preferences).toByteArray()
        val restored = GaiaState.parseFrom(encoded)
        assertEquals(preferences, restored.toAppSettings())
        assertEquals(previous.accountId, restored.accountId)
        assertEquals(previous.draftText, restored.draftText)
        assertEquals(previous.ttsModelsByProviderMap, restored.ttsModelsByProviderMap)
        val cleared = restored.withSettings(preferences.copy(reasoningEffortsByModel = mapOf("other" to "low")))
        assertEquals(mapOf("other" to "low"), GaiaState.parseFrom(cleared.toByteArray()).toAppSettings().reasoningEffortsByModel)
    }

    @Test fun `existing preferences migrate with no explicit reasoning override`() {
        val legacy =
            GaiaState
                .newBuilder()
                .setSettingsInitialized(
                    true,
                ).setDefaultModel("existing")
                .setDefaultInstructions("Retained")
                .build()
        val restored = GaiaState.parseFrom(legacy.toByteArray()).toAppSettings()
        assertEquals("existing", restored.model)
        assertEquals("Retained", restored.instructions)
        assertEquals(emptyMap<String, String>(), restored.reasoningEffortsByModel)
        assertEquals(true, restored.showRunStatusAndDuration)
        assertEquals(true, restored.providerStreamingEnabled)
        assertEquals(AppSettings(), GaiaState.getDefaultInstance().toAppSettings())
    }
}
