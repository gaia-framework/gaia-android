package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.RealtimeProvider
import com.gaiaframework.gaia.core.model.RealtimeVoice
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.feature.voice.TranslationText
import com.gaiaframework.gaia.feature.voice.TranslationTranscript
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceSetup
import com.gaiaframework.gaia.feature.voice.VoiceUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VoiceSetupPresentationTest {
    @get:Rule val compose = createComposeRule()
    private val actions = mutableListOf<VoiceAction>()
    private val starts = mutableListOf<VoiceSessionMode>()
    private val state =
        mutableStateOf(
            VoiceUiState(
                loading = false,
                providers = listOf(RealtimeProvider("openai", true, null, emptyList(), null, emptyList())),
                selectedProvider = "openai",
                selectedModel = "live",
                models = listOf(VoiceModel("live", "GPT Live", "openai", "live"), VoiceModel("realtime", "Realtime", "openai", "realtime")),
            ),
        )

    @Test fun lightSetupSeparatesCallAndTranslation() = setupChoices(false, 1f)

    @Test fun darkLargeTextSetupKeepsLaunchAndChoicesReachable() = setupChoices(true, 2f)

    @Test
    fun providerSearchSelectsTheDeploymentEvenWhenModelNamesMatch() {
        val azure = VoiceModel("azure:live", "GPT Live", "azure", "live")
        state.value = state.value.copy(models = state.value.models + azure)
        compose.setContent {
            GaiaTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    VoiceSetup(state.value, actions::add, starts::add)
                }
            }
        }
        compose.onNodeWithText("OpenAI").performScrollTo().performClick()
        compose.onNodeWithText("Search Provider").performTextReplacement("azur")
        compose.onNodeWithTag("choice-azure").performClick()
        assertEquals(listOf(VoiceAction.SelectProvider("azure")), actions)
        assertTrue(starts.isEmpty())
    }

    @Test
    fun completedTranscriptCopiesAndRequiresConfirmationToClear() {
        val text = mutableStateOf<TranslationText?>(TranslationText("First line", "Translated line"))
        compose.setContent { GaiaTheme { text.value?.let { TranslationTranscript(it) { text.value = null } } } }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val clipboard = compose.runOnIdle { context.getSystemService(android.content.ClipboardManager::class.java) }
        compose.onNodeWithContentDescription("Copy Original").performClick()
        compose.waitUntil(5000) {
            clipboard.primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString() == "First line"
        }
        compose.onNodeWithContentDescription("Copy Translation").performClick()
        compose.waitUntil(5000) {
            clipboard.primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString() == "Translated line"
        }
        compose.onNodeWithText("Clear transcript").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Translated line").assertExists()
        compose.onNodeWithText("Clear transcript").performClick()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Clear transcript")).performClick()
        compose.onNodeWithText("Translated line").assertDoesNotExist()
    }

    private fun setupChoices(
        dark: Boolean,
        scale: Float,
    ) {
        compose.setContent {
            GaiaTheme(darkTheme = dark) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                        VoiceSetup(state.value, actions::add, starts::add)
                    }
                }
            }
        }
        compose.onNodeWithText("Translation target language").assertDoesNotExist()
        compose.onNodeWithText("GPT Live").performScrollTo().performClick()
        compose.onNodeWithText("Realtime").performClick()
        assertEquals(VoiceAction.SelectModel("realtime"), actions.last())
        // Exercise the enabled action without racing pointer routing from the closing picker window.
        afterPickerDismissal("Model", "Start voice call")
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(listOf(VoiceSessionMode.Call), starts) }
        compose.onNodeWithText("Call in a conversation").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Translate").performScrollTo().performClick()
        compose.onNodeWithText("Call settings").assertDoesNotExist()
        compose.onNodeWithText("Spanish").performScrollTo().performClick()
        compose.onNodeWithText("Search Translation target language").performTextReplacement("french")
        compose.onNodeWithTag("choice-fr").performClick()
        assertEquals(VoiceAction.TargetLanguageChanged("fr"), actions.last())
        afterPickerDismissal("Translation target language", "Play translated audio").performClick()
        assertEquals(VoiceAction.PlayTranslationChanged(false), actions.last())
        compose
            .onNode(
                hasText("Live translation") and
                    hasClickAction(),
            ).performScrollTo()
            .performClick()
        compose.runOnIdle { assertEquals(listOf(VoiceSessionMode.Call, VoiceSessionMode.Translation), starts) }
        compose.onNodeWithText("Call").performScrollTo().performClick()
        compose.onNodeWithText("Advanced call options").performScrollTo().performClick()
        compose.onNodeWithText("Conversation ID for inline call").performScrollTo().performTextInput("conversation")
        assertEquals(VoiceAction.ConversationChanged("conversation"), actions.last())
        compose.runOnIdle { state.value = state.value.copy(conversationId = "conversation") }
        compose.onNodeWithText("Call in a conversation").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(VoiceSessionMode.Call, VoiceSessionMode.Translation, VoiceSessionMode.Inline), starts)
        }
    }

    private fun afterPickerDismissal(
        label: String,
        action: String,
    ): SemanticsNodeInteraction {
        compose.onNodeWithTag("choice-dialog-$label").assertDoesNotExist()
        compose.awaitVoiceHostWindow(label)
        // API 26 can resize the scroll viewport after the host has already regained focus.
        val control = compose.onNodeWithText(action)
        compose.waitUntil(5_000) { control.performScrollTo().isDisplayed() }
        return control.assertIsDisplayed()
    }

    @Test fun expandedInstructionsEditTheCallDraftWithoutLaunchingAudio() {
        compose.setContent {
            GaiaTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    VoiceSetup(state.value, { action ->
                        actions += action
                        if (action is VoiceAction.InstructionsChanged) state.value = state.value.copy(instructions = action.value)
                    }, starts::add)
                }
            }
        }
        compose.onNodeWithText("Advanced call options").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Expand Realtime instructions").performScrollTo().performClick()
        compose.onNodeWithTag("expanded-text-input").performTextReplacement("Answer concisely.\nRespect interruptions.")
        closeSoftKeyboard()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle {
            assertEquals("Answer concisely.\nRespect interruptions.", state.value.instructions)
            assertTrue(starts.isEmpty())
        }
    }

    @Test
    fun catalogOnlyCallsStayAvailableWithoutRequestingAudioForUnsupportedModes() {
        val voice = RealtimeVoice("alloy", "Alloy", type = null, tone = null, description = null)
        val model = VoiceModel("azure:live", "GPT Live", "azure", "live", voices = listOf(voice), configured = true)
        state.value =
            state.value.copy(
                selectedProvider = model.provider,
                selectedVoice = voice.id,
                models = listOf(model),
                providers = emptyList(),
            )
        compose.setContent {
            GaiaTheme(dynamicColor = false) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                        VoiceSetup(state.value, actions::add, starts::add)
                    }
                }
            }
        }
        compose.onNodeWithText("Start voice call").performScrollTo().assertIsEnabled()
        capture("call")
        compose.onNodeWithText("Call in a conversation").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Translate").performScrollTo().performClick()
        compose.onNode(hasText("Live translation") and hasClickAction()).assertDoesNotExist()
        compose.onNodeWithText("Translation target language").assertDoesNotExist()
        compose.onNodeWithText("Live translation needs OpenAI Realtime.", substring = true).performScrollTo().assertExists()
        capture("translation")
        compose.runOnIdle { state.value = state.value.copy(models = emptyList()) }
        compose.onNodeWithText("Call").performScrollTo().performClick()
        compose.onNodeWithText("Start voice call").performScrollTo().assertIsNotEnabled()
        assertTrue(starts.isEmpty())
    }

    private fun capture(label: String) {
        if (InstrumentationRegistry.getArguments().getString("gaiaVoiceScreenshots") != "true") return
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        cache.resolve("voice-setup-$label.png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test fun loadingDoesNotLaunchAnUnconfiguredSession() {
        state.value = state.value.copy(loading = true)
        compose.setContent { GaiaTheme { Column { VoiceSetup(state.value, actions::add, starts::add) } } }
        compose.onNodeWithText("Start voice call").assertIsNotEnabled()
        assertTrue(starts.isEmpty())
    }
}
