package com.gaiaframework.gaia

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.RealtimeVoice
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.InlineVoiceConfiguration
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChatVoiceDefaultsPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightCallDialogResolvesInheritedModelAndVoice() = inheritedCall(dark = false, fontScale = 1f)

    @Test fun darkLargeTextCallDialogCanStartWithInheritedDefaults() = inheritedCall(dark = true, fontScale = 2f)

    private fun inheritedCall(
        dark: Boolean,
        fontScale: Float,
    ) {
        var starts = 0
        val state =
            ChatsUiState(
                realtimeProvider = "openai",
                realtimeModel = "",
                realtimeVoice = "",
                voiceModels = listOf(model("first", "First model", "first"), model("preferred", "Preferred model", "preferred")),
                voiceDefaultModels = mapOf("openai" to "preferred"),
            )
        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    InlineVoiceConfiguration(state, {}, {}, { starts++ })
                }
            }
        }
        compose.onNodeWithTag("choice-picker-Call model").assertTextContains("Preferred model", substring = true)
        compose.onNodeWithTag("choice-picker-Voice").assertTextContains("preferred", substring = true)
        compose.onNodeWithText("Start call").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, starts) }
    }

    private fun model(
        id: String,
        title: String,
        voice: String,
    ) = VoiceModel(
        id = "openai:$id",
        displayName = title,
        provider = "openai",
        providerModel = id,
        voices = listOf(RealtimeVoice(voice, voice, null, null, null)),
        defaultVoice = voice,
        configured = true,
    )
}
