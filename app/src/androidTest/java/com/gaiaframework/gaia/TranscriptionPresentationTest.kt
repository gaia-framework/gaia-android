package com.gaiaframework.gaia

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso.closeSoftKeyboard
import com.gaiaframework.gaia.core.model.TranscriptSegment
import com.gaiaframework.gaia.core.model.TranscriptionAudio
import com.gaiaframework.gaia.core.model.TranscriptionCapabilities
import com.gaiaframework.gaia.core.model.TranscriptionLimits
import com.gaiaframework.gaia.core.model.TranscriptionModel
import com.gaiaframework.gaia.core.model.TranscriptionResult
import com.gaiaframework.gaia.feature.transcription.TranscriptPhase
import com.gaiaframework.gaia.feature.transcription.TranscriptionAction
import com.gaiaframework.gaia.feature.transcription.TranscriptionContent
import com.gaiaframework.gaia.feature.transcription.TranscriptionForm
import com.gaiaframework.gaia.feature.transcription.TranscriptionPlatformActions
import com.gaiaframework.gaia.feature.transcription.TranscriptionUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TranscriptionPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightFileFormUsesExpandedContextAndExplicitImportRecordAndExport() = file(false, 1f)

    @Test fun darkLargeFileFormKeepsControlsReachable() = file(true, 2f)

    @Test fun lightLiveControlsKeepProvisionalTextSeparateAndExposeSegments() = live(false, 1f)

    @Test fun darkLargeLiveControlsKeepProvisionalTextSeparateAndExposeSegments() = live(true, 2f)

    private fun file(
        dark: Boolean,
        scale: Float,
    ) {
        var state by mutableStateOf(initial())
        val actions = mutableListOf<TranscriptionAction>()
        val exports = mutableListOf<Boolean>()
        var imports = 0
        val platform = TranscriptionPlatformActions({ imports++ }, actions::add, exports::add)
        compose.setContent {
            ParityTestSurface(dark, scale) {
                TranscriptionContent(state, {
                    actions += it
                    if (it is TranscriptionAction.Edit) state = state.copy(form = it.form)
                }, platform)
            }
        }
        scrollTo("Choose audio")
        compose.onNodeWithText("Choose audio").performScrollTo().performClick()
        scrollTo("Record a voice note")
        compose.onNodeWithText("Record a voice note").performScrollTo().performClick()
        scrollTo("Options")
        compose.onNodeWithText("Options").performScrollTo().performClick()
        scrollTo("Include word timestamps")
        compose.onNodeWithText("Include word timestamps").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            val caps = checkNotNull(state.capabilities)
            state = state.copy(capabilities = caps.copy(models = caps.models.map { it.copy(settings = listOf("prompt")) }))
        }
        compose.onNodeWithText("Include word timestamps").assertDoesNotExist()
        compose.onNodeWithContentDescription("Expand Context / spelling hints").performScrollTo().performClick()
        compose.onNodeWithTag("expanded-text-input").performTextReplacement("Spell GAIA correctly.\nKeep natural punctuation.")
        closeSoftKeyboard()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle {
            assertEquals(1, imports)
            assertTrue(TranscriptionAction.Record in actions)
            assertTrue(state.form.prompt.contains("natural punctuation"))
            state = state.copy(result = TranscriptionResult("Complete transcript."), phase = TranscriptPhase.Completed)
        }
        compose.onNodeWithTag("transcription-content").performScrollToNode(hasText("Export text"))
        compose.onNodeWithText("Export text").performScrollTo().performClick()
        compose.onNodeWithText("Export JSON").performScrollTo().performClick()
        compose.onNodeWithText("Word timings").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(false, true), exports)
            state = state.copy(result = TranscriptionResult("Hello", words = listOf(TranscriptSegment("", "Hello", null, 0.08, 0.24))))
        }
        scrollTo("Word timings")
        compose.onNodeWithText("Word timings").performScrollTo().performClick()
        compose.onNodeWithText("0.08–0.24 s").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close word timings").performClick()
    }

    private fun live(
        dark: Boolean,
        scale: Float,
    ) {
        val state =
            initial().copy(
                form = initial().form.copy(live = true),
                resultLive = true,
                phase = TranscriptPhase.Listening,
                provisional = true,
                provisionalText = "Still listening.",
                result =
                    TranscriptionResult(
                        "Final sentence.\nStill listening.",
                        listOf(TranscriptSegment("one", "Final sentence.", "Speaker 1", 1.0, 2.0)),
                    ),
            )
        val actions = mutableListOf<TranscriptionAction>()
        compose.setContent {
            ParityTestSurface(dark, scale) {
                TranscriptionContent(state, actions::add, TranscriptionPlatformActions({}, actions::add, {}))
            }
        }
        compose.onNodeWithText("Finish turn").assertIsDisplayed().performClick()
        compose.onNodeWithText("Stop").assertIsDisplayed().performClick()
        scrollTo("Still listening.")
        compose.onNodeWithText("Still listening.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Segments and timestamps").performScrollTo().performClick()
        compose.onNodeWithText("Speaker 1 · 00:00:01–00:00:02").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close segments").performClick()
        compose.runOnIdle { assertEquals(listOf(TranscriptionAction.Commit, TranscriptionAction.Stop), actions) }
    }

    private fun initial(): TranscriptionUiState {
        val model =
            TranscriptionModel(
                "fixture/model",
                "Fixture model",
                listOf("file", "file-stream", "live"),
                listOf("prompt", "timestamps"),
                listOf("wav"),
                1_024L,
                liveBehavior = "committed-turn",
            )
        return TranscriptionUiState(
            capabilities =
                TranscriptionCapabilities(
                    listOf(model),
                    model.id,
                    model.id,
                    TranscriptionLimits(60_000, 10_000, 5_000, 4_800),
                ),
            loading = false,
            form = TranscriptionForm(modelId = model.id),
            audio = TranscriptionAudio("fixture.wav", "audio/wav", byteArrayOf(1, 2)),
        )
    }

    private fun scrollTo(text: String) {
        compose.onNodeWithTag("transcription-content").performScrollToNode(hasText(text))
    }
}
