package com.gaiaframework.gaia.feature.chats

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.gaiaframework.gaia.core.model.AudioUnderstandingRequest
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ChatInputLimits
import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.ImageCatalog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChatAudioOptionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val limits = ChatInputLimits(audioSegmentSeconds = 900, uploadPartBytes = 8388608, maxAudioUploadBytes = 268435456)
    private val model =
        CatalogModel(
            "modern",
            "Modern",
            "llm",
            inputModalities = listOf("audio"),
            inputLimits = limits,
            supportsFastMode = true,
        )
    private val older = model.copy(id = "older", name = "Older", supportsFastMode = false, inputLimits = null)
    private val initial = ChatsUiState(selectedModel = model.id, imageCatalog = ImageCatalog(chatModels = listOf(model, older)))
    private var state by mutableStateOf(initial)

    private fun dispatch(action: ChatsAction) {
        state = ChatActionReducer.reduce(state, action, ChatDraft(null, "")).state
    }

    @Test
    fun audioShowsSegmentCostsAndValidatesRangesWithKnownDuration() {
        val audio = ChatUploadSource("sample.wav", 12000000, "audio/wav", 1_000_000_000) { error("Do not open until sending") }
        state = initial.addUploads(listOf(audio))
        compose.setContent { MaterialTheme { Column { DraftMediaOptions(state, false, ::dispatch) } } }

        compose.onNodeWithContentDescription("Remove sample.wav").assertIsEnabled()
        compose.onNodeWithText("GAIA splits long audio into 900-second sections", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Audio review · Whole clip").performClick()
        compose.onNodeWithTag("choice-picker-Audio section").performClick()
        compose.onNodeWithTag("choice-range").performClick()
        val apply = compose.onNodeWithText("Apply")
        apply.assertIsNotEnabled()
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performScrollTo().performTextReplacement("2.25")
        fields[1].performScrollTo().performTextReplacement("1000.01")
        apply.assertIsNotEnabled()
        fields[1].performTextReplacement("950")
        apply.assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(AudioUnderstandingRequest(2.25, 950.0), state.audioRequest())
            state = state.copy(isSending = true, uploadProgress = ChatUploadProgress(1024, 8192, true))
        }
        compose.onNodeWithContentDescription("Remove sample.wav").assertIsNotEnabled()
        compose.onNodeWithText("Checking files · Remaining 1").assertIsDisplayed()
        compose.onNodeWithText("Audio review · 2.25–950 s").assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(uploadProgress = ChatUploadProgress(2048, 8192, false)) }
        compose.onNodeWithText("Uploading files · Remaining 1").assertIsDisplayed()
    }

    @Test
    fun fastModeIsOffByDefaultAndHiddenForUnsupportedModels() {
        compose.setContent { MaterialTheme { Column { ChatModelOptions(state, ::dispatch) } } }

        compose.onNodeWithText("Faster responses cost more", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Fast mode").assertIsOff().performClick()
        compose.onNodeWithText("Fast mode").assertIsOn()
        compose.onNodeWithTag("choice-picker-Model").performClick()
        compose.onNodeWithTag("choice-older").performClick()
        compose.onNodeWithText("Fast mode").assertDoesNotExist()
        compose.onNodeWithTag("choice-picker-Model").performClick()
        compose.onNodeWithTag("choice-modern").performClick()
        compose.onNodeWithText("Fast mode").assertIsOn()
    }
}
