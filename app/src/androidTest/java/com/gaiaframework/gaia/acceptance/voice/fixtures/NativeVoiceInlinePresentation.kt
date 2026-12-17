package com.gaiaframework.gaia

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.ui.LocalImageMediaRepository
import com.gaiaframework.gaia.feature.chats.ChatsScreen
import com.gaiaframework.gaia.feature.chats.ChatsViewModel
import com.gaiaframework.gaia.feature.chats.LocalComputerPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** The real conversation screen uses the same media owner as standalone acceptance. */
internal class NativeVoiceInlinePresentation private constructor(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeImageLiveFixture,
    private val model: ChatsViewModel,
    private val conversationId: String,
) {
    @Composable
    fun render() {
        CompositionLocalProvider(
            LocalImageMediaRepository provides fixture.images,
            LocalComputerPicker provides remember { fixture.computerPickerViewModel() },
        ) {
            ChatsScreen(initialRoute = "chat/$conversationId", viewModel = model)
        }
    }

    fun start(live: VoiceModel) {
        compose.waitUntil(20_000) {
            !model.state.value.isLoadingMessages &&
                model.state.value.selectedConversationId == conversationId &&
                model.state.value.voiceModels
                    .any { it.id == live.id }
        }

        compose.onNodeWithText("Voice", substring = false).performClick()
        compose.onNodeWithTag("choice-picker-Call model").performScrollTo().performClick()
        compose.onNodeWithTag("choice-list-Call model").performScrollToNode(hasTestTag("choice-${live.id}"))
        compose.onNodeWithTag("choice-${live.id}").performClick()
        compose.onNodeWithText("Start call").performClick()
    }

    fun close() = fixture.close()

    companion object {
        fun createIfRequested(
            context: Context,
            bridge: String,
            voice: NativeVoiceLiveFixture,
            compose: ComposeContentTestRule,
            store: ViewModelStore,
        ): NativeVoiceInlinePresentation? {
            if (InstrumentationRegistry.getArguments().getString("nativeVoiceInline") != "true") return null

            val (fixture, id) =
                runBlocking {
                    val id =
                        withContext(Dispatchers.IO) {
                            voice.connection.bare.newCall(Request.Builder().url("$bridge/approval-conversation").build()).execute().use {
                                check(it.isSuccessful)
                                JSONObject(it.body.string()).getString("conversationId")
                            }
                        }
                    NativeImageLiveFixture.create(
                        context,
                        bridge,
                        "openai/gpt-6-astra",
                        emptyList(),
                        voice.chatVoice,
                    ) to id
                }
            lateinit var model: ChatsViewModel
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                model = fixture.viewModel()
                store.put("inline-voice-acceptance", model)
                voice.presentedReview = model.voiceReviewState
                voice.reviewAction = model.onVoiceReview
            }

            return NativeVoiceInlinePresentation(compose, fixture, model, id)
        }
    }
}
