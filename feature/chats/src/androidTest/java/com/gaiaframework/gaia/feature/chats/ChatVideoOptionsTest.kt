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
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.VideoUnderstandingCapabilities
import com.gaiaframework.gaia.core.model.VideoUnderstandingRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class ChatVideoOptionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val policy = VideoUnderstandingCapabilities(listOf("client", "server"), "client", listOf("auto", "full", "range"), 3600)
    private val model = CatalogModel("video", "Video", "llm", inputModalities = listOf("video"), videoUnderstanding = policy)
    private val textOnly = CatalogModel("text", "Text only", "llm", inputModalities = listOf("text"))
    private val clip = ChatImageAttachment("clip", "Clip.mp4", "video/mp4", "", mediaId = "saved")
    private val initial =
        ChatsUiState(
            selectedModel = model.id,
            imageCatalog = ImageCatalog(chatModels = listOf(model, textOnly)),
            attachments = listOf(clip),
        )
    private var state by mutableStateOf(initial)

    private fun dispatch(action: ChatsAction) {
        state = ChatActionReducer.reduce(state, action, ChatDraft(null, "")).state
    }

    private fun showDraft() {
        compose.setContent { MaterialTheme { Column { DraftVideoOptions(state, false, ::dispatch) } } }
    }

    private fun choose(
        label: String,
        id: String,
    ) {
        compose
            .onNodeWithTag("choice-picker-$label")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithTag("choice-$id").assertIsDisplayed().performClick()
    }

    @Test
    fun fullVideoAndHostedRangeRequireExplicitApplyAndValidTimes() {
        showDraft()
        compose.onNodeWithText("Video options · GAIA managed · Automatic").assertIsDisplayed().performClick()
        choose("Review this clip", "full")
        compose.onNodeWithText("Review timestamped samples", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle { assertEquals(VideoUnderstandingRequest("client", "full"), state.videoRequest()) }

        compose.onNodeWithText("Video options · GAIA managed · Full video").performClick()
        choose("Video processing", "server")
        compose.onNodeWithText("expires after 1 h", substring = true).performScrollTo().assertIsDisplayed()
        choose("Review this clip", "range")
        val apply = compose.onNodeWithText("Apply")
        apply.assertIsNotEnabled()
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performScrollTo().performTextReplacement("3.25")
        fields[1].performScrollTo().performTextReplacement("2")
        apply.assertIsNotEnabled()
        fields[1].performTextReplacement("5.75")
        compose.runOnIdle { assertEquals(VideoUnderstandingRequest("client", "full"), state.videoRequest()) }
        apply.assertIsEnabled().performClick()
        compose.onNodeWithText("Video options · Provider hosted · 3.25–5.75 s").assertIsDisplayed()
        compose.runOnIdle { assertEquals(VideoUnderstandingRequest("server", "range", 3.25, 5.75), state.videoRequest()) }
    }

    @Test
    fun singleModeHasNoProcessingSelectorAndMultipleVideosHaveNoReviewSelector() {
        val hostedPolicy = policy.copy(allowedExecutionModes = listOf("server"), defaultExecutionMode = "server")
        state = state.copy(imageCatalog = ImageCatalog(chatModels = listOf(model.copy(videoUnderstanding = hostedPolicy))))
        showDraft()
        compose.onNodeWithText("Video options · Provider hosted · Automatic").performClick()
        compose.onNodeWithTag("choice-picker-Video processing").assertDoesNotExist()
        choose("Review this clip", "full")
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertEquals(VideoUnderstandingRequest("server", "auto"), state.videoRequest())
            state = state.copy(attachments = listOf(clip, clip.copy(id = "second", mediaId = "other")))
        }
        compose.onNodeWithText("Video options", substring = true).assertDoesNotExist()
        compose.onNodeWithText("temporary copies", substring = true).assertIsDisplayed()
        compose.runOnIdle { state = state.copy(imageCatalog = initial.imageCatalog) }
        compose.onNodeWithText("Video options · GAIA managed").performClick()
        compose.onNodeWithTag("choice-picker-Video processing").assertIsDisplayed()
        compose.onNodeWithTag("choice-picker-Review this clip").assertDoesNotExist()
    }

    @Test
    fun processingChoiceAppliesToVideoHistoryOnlyOnTheChosenModel() {
        val message = ConversationMessage("id", null, "user", null, listOf(RunContent("video", mediaId = "saved")), null, "chat")
        state = state.copy(attachments = emptyList(), messages = listOf(message))
        compose.setContent { MaterialTheme { Column { ChatModelOptions(state, ::dispatch) } } }

        compose.onNodeWithTag("choice-picker-Video processing").performClick()
        compose.onNodeWithTag("choice-server").performClick()
        compose.runOnIdle { assertEquals(VideoUnderstandingRequest("server", "auto"), state.videoRequest()) }
        compose.onNodeWithTag("choice-picker-Model").performClick()
        compose.onNodeWithTag("choice-text").performClick()
        compose.onNodeWithTag("choice-picker-Video processing").assertDoesNotExist()
        compose.runOnIdle { assertNull(state.videoRequest()) }
        compose.onNodeWithTag("choice-picker-Model").performClick()
        compose.onNodeWithTag("choice-video").performClick()
        compose.onNodeWithText("Provider hosted").assertIsDisplayed()
        compose.runOnIdle { assertEquals(VideoUnderstandingRequest("server", "auto"), state.videoRequest()) }
    }
}
