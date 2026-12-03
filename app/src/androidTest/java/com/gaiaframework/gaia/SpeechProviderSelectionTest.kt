package com.gaiaframework.gaia

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.model.SpeechClip
import com.gaiaframework.gaia.core.model.SpeechModel
import com.gaiaframework.gaia.core.model.SpeechVoice
import com.gaiaframework.gaia.feature.speech.SpeechScreen
import com.gaiaframework.gaia.feature.speech.SpeechViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Native provider selection without network, audio or retained account stores. */
@RunWith(AndroidJUnit4::class)
class SpeechProviderSelectionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun providerSwitchFiltersVoicesAndRestoresIndependentModels() {
        val repository =
            object : SpeechRepository {
                override val playbackActive = MutableStateFlow(false)

                override suspend fun voices() =
                    listOf(
                        SpeechVoice("azure:Adri", "Adri", "azure", null, "en"),
                        SpeechVoice("google:Zephyr", "Zephyr", "google", null, "en"),
                        SpeechVoice("google:Kore", "Kore", "google", null, "en"),
                    )

                override suspend fun models() =
                    listOf(
                        SpeechModel("azure/model", "azure", "Azure fixture"),
                        SpeechModel("google/model", "google", "Google fixture"),
                    )

                override suspend fun modelPreferences() = mapOf("azure" to "azure/model", "google" to "google/model")

                override suspend fun clips() = emptyList<SpeechClip>()

                override suspend fun synthesize(
                    text: String,
                    voiceName: String,
                    provider: String,
                    model: String?,
                    instructions: String?,
                ): SpeechClip = error("This fixture must not generate speech.")

                override suspend fun speak(
                    text: String,
                    voiceName: String,
                    provider: String,
                    model: String?,
                    instructions: String?,
                ) = error("This fixture must not play audio.")

                override suspend fun play(id: String) = Unit

                override suspend fun stop() {
                    playbackActive.value = false
                }

                override suspend fun rename(
                    id: String,
                    displayName: String,
                ) = Unit

                override suspend fun delete(id: String) = Unit

                override suspend fun clear() = Unit
            }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val store = ViewModelStore()
        lateinit var viewModel: SpeechViewModel

        try {
            instrumentation.runOnMainSync {
                viewModel = SpeechViewModel(repository)
                store.put("speech", viewModel)
            }
            compose.setContent {
                MaterialTheme {
                    SpeechScreen(modifier = Modifier.width(320.dp).height(360.dp), viewModel = viewModel)
                }
            }
            compose.waitUntil { !viewModel.state.value.isLoading }
            scrollTo(hasText("Stop playback")).assertIsNotEnabled()
            compose.runOnIdle { repository.playbackActive.value = true }
            compose.onNodeWithText("Stop playback").assertIsEnabled().performClick()
            compose.onNodeWithText("Stop playback").assertIsNotEnabled()

            scrollTo(hasContentDescription("Expand Delivery instructions (optional)")).performClick()
            compose.onNodeWithTag("expanded-text-input").performTextReplacement("Use a calm delivery.\nKeep natural pauses.")
            closeSoftKeyboard()
            compose.onNodeWithText("Done").performClick()
            compose.runOnIdle { assertEquals("Use a calm delivery.\nKeep natural pauses.", viewModel.state.value.instructions) }
            scrollTo(hasText("Voice provider: azure")).performClick()
            compose.onNodeWithText("google").performClick()
            scrollTo(hasTestTag("choice-picker-Speech model")).assertTextContains("Google fixture")
            scrollTo(hasTestTag("choice-picker-Voice")).performClick()
            compose.onNodeWithText("Adri").assertDoesNotExist()
            compose.onNodeWithTag("choice-google:Kore").performClick()
            compose.runOnIdle { assertEquals("google:Kore", viewModel.state.value.selectedVoiceId) }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("choice-dialog-Voice").fetchSemanticsNodes().isEmpty()
            }
            scrollTo(hasTestTag("choice-picker-Voice")).assertTextContains("Kore")

            scrollTo(hasText("Voice provider: google")).performClick()
            compose.onNodeWithText("azure").performClick()
            scrollTo(hasTestTag("choice-picker-Speech model")).assertTextContains("Azure fixture")
        } finally {
            instrumentation.runOnMainSync { store.clear() }
        }
    }

    private fun scrollTo(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(matcher)
        return compose.onNode(matcher).assertIsDisplayed()
    }
}
