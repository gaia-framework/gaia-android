package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.RealtimeVoice
import com.gaiaframework.gaia.core.model.SpeechVoice
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.feature.settings.SettingsAction
import com.gaiaframework.gaia.feature.settings.SettingsUiState
import com.gaiaframework.gaia.feature.settings.SettingsVoiceCatalog
import com.gaiaframework.gaia.feature.settings.VoiceSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VoiceSettingsPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightSettingsSelectCatalogVoicesAndResetDependentChoices() = selectors(dark = false, fontScale = 1f)

    @Test fun darkLargeTextSettingsKeepEverySelectorReachable() = selectors(dark = true, fontScale = 2f)

    @Test fun failedDiscoveryPreservesSavedValuesAndOffersRetry() {
        val actions = mutableListOf<SettingsAction>()
        compose.setContent {
            GaiaTheme {
                Box(Modifier.size(320.dp, 560.dp).verticalScroll(rememberScrollState())) {
                    VoiceSettings(
                        SettingsUiState(
                            settings = AppSettings(voice = "saved:voice"),
                            voiceCatalog =
                                SettingsVoiceCatalog(
                                    speechLoading = false,
                                    realtimeLoading = false,
                                    speechFailed = true,
                                    realtimeFailed = true,
                                ),
                        ),
                        actions::add,
                    )
                }
            }
        }
        compose.onNodeWithText("saved:voice").assertIsDisplayed()
        compose.onNodeWithTag("choice-picker-Default speech voice").assertIsNotEnabled()
        compose.onNodeWithTag("choice-picker-Realtime provider").assertIsNotEnabled()
        compose.onNodeWithText("Retry voice options").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(SettingsAction.ReloadVoiceCatalog), actions) }
    }

    private fun selectors(
        dark: Boolean,
        fontScale: Float,
    ) {
        var settings by mutableStateOf(AppSettings(realtimeProvider = "alpha", realtimeModel = "one", realtimeVoice = "first"))
        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Box(Modifier.size(320.dp, 560.dp).verticalScroll(rememberScrollState())) {
                        VoiceSettings(SettingsUiState(settings = settings, voiceCatalog = catalog())) { action ->
                            if (action is SettingsAction.Edit) settings = action.settings
                        }
                    }
                }
            }
        }
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        choose("Realtime provider", "ALPHA")
        choose("Realtime model", "First model")
        compose.runOnIdle {
            assertEquals("one", settings.realtimeModel)
            assertEquals("first", settings.realtimeVoice)
        }
        choose("Default speech voice", "Kore · google")
        compose.runOnIdle { assertEquals("google:Kore", settings.voice) }
        choose("Realtime model", "Second model")
        compose.runOnIdle {
            assertEquals("two", settings.realtimeModel)
            assertEquals("", settings.realtimeVoice)
        }
        open("Realtime voice")
        compose.onNodeWithText("First voice").assertDoesNotExist()
        compose.onNodeWithText("Second voice").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("second", settings.realtimeVoice) }
        choose("Realtime model", "Second model")
        compose.runOnIdle { assertEquals("second", settings.realtimeVoice) }
        choose("Realtime provider", "BETA")
        compose.runOnIdle {
            assertEquals("beta", settings.realtimeProvider)
            assertEquals("", settings.realtimeModel)
            assertEquals("", settings.realtimeVoice)
            assertEquals("google:Kore", settings.voice)
        }
        choose("Realtime voice", "Beta voice")
        choose("Realtime model", "Provider default")
        compose.runOnIdle { assertEquals("beta-voice", settings.realtimeVoice) }
    }

    private fun open(label: String) {
        compose.awaitVoiceHostWindow(label)
        try {
            openReadyPicker(label)
        } catch (error: Throwable) {
            compose.captureVoiceWindowFailure(label, error)
            throw error
        }
    }

    private fun openReadyPicker(label: String) {
        compose
            .onNodeWithTag("choice-picker-$label")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        // Android attaches dialog windows outside Compose's frame clock.
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasTestTag("choice-dialog-$label")).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithTag("choice-dialog-$label").assertIsDisplayed()
    }

    private fun choose(
        label: String,
        title: String,
    ) {
        open(label)
        compose.onNodeWithTag("choice-list-$label").performScrollToNode(hasText(title))
        compose.onNode(hasText(title) and hasAnyAncestor(hasTestTag("choice-dialog-$label"))).assertIsDisplayed().performClick()
        compose.onNodeWithTag("choice-dialog-$label").assertDoesNotExist()
        compose.awaitVoiceHostWindow(label)
    }

    private fun catalog() =
        SettingsVoiceCatalog(
            speechVoices = listOf(SpeechVoice("opaque-id", "Kore", "google", null, "en")),
            models =
                listOf(
                    model("alpha", "one", "First model", "first", "First voice"),
                    model("alpha", "two", "Second model", "second", "Second voice"),
                    model("beta", "beta-model", "Beta model", "beta-voice", "Beta voice"),
                ),
            speechLoading = false,
            realtimeLoading = false,
        )

    private fun model(
        provider: String,
        id: String,
        title: String,
        voice: String,
        voiceTitle: String,
    ) = VoiceModel(
        id = "$provider:$id",
        displayName = title,
        provider = provider,
        providerModel = id,
        voices = listOf(RealtimeVoice(voice, voiceTitle, null, null, null)),
        defaultVoice = voice,
        configured = true,
    )
}
