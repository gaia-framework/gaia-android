package com.gaiaframework.gaia

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.model.SpeechClip
import com.gaiaframework.gaia.core.model.SpeechVoice
import com.gaiaframework.gaia.feature.speech.SpeechScreen
import com.gaiaframework.gaia.feature.speech.SpeechViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises clip controls without network, device storage, or audible output. */
@RunWith(AndroidJUnit4::class)
class SpeechClipPresentationTest {
    @get:Rule
    val compose = createComposeRule()
    private val repository = ClipPresentationRepository()
    private val store = ViewModelStore()
    private lateinit var viewModel: SpeechViewModel

    @Before
    fun createViewModel() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            viewModel = SpeechViewModel(repository)
            store.put("speech", viewModel)
        }
    }

    @After
    fun disposeViewModel() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }
    }

    @Test
    fun clipIconsPreservePlayRenameAndConfirmedDelete() {
        compose.setContent { GaiaTheme { SpeechScreen(viewModel = viewModel) } }
        compose.waitUntil { !viewModel.state.value.isLoading }
        compose
            .onNode(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
            ).performScrollToNode(hasContentDescription("Play clip"))
        compose.onNodeWithContentDescription("Play clip").performClick()
        compose.runOnIdle { assertEquals("clip", repository.played) }
        compose.onNodeWithContentDescription("Rename clip").performClick()
        compose.onNodeWithText("Clip name").performTextReplacement("")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Clip name").performTextReplacement("Updated clip")
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil {
            viewModel.state.value.clips
                .single()
                .displayName == "Updated clip"
        }
        // The repository can update before the rename dialog leaves the semantics tree.
        compose.waitUntil { compose.onAllNodesWithText("Clip name").fetchSemanticsNodes().isEmpty() }
        compose
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToNode(hasContentDescription("Delete clip"))

        compose.onNodeWithContentDescription("Delete clip").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, repository.deletions) }
        compose.onNodeWithContentDescription("Delete clip").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.waitUntil {
            viewModel.state.value.clips
                .isEmpty()
        }
        compose.runOnIdle { assertEquals(1, repository.deletions) }
    }
}

private class ClipPresentationRepository : SpeechRepository {
    override val playbackActive = MutableStateFlow(false)
    private var clip: SpeechClip? = SpeechClip("clip", "Test clip", "Kore", "google", "A short excerpt.", 0, 0, "")
    var played: String? = null
    var deletions = 0

    override suspend fun voices() = listOf(SpeechVoice("google:Kore", "Kore", "google", null, "en"))

    override suspend fun clips() = listOfNotNull(clip)

    override suspend fun synthesize(
        text: String,
        voiceName: String,
        provider: String,
        model: String?,
        instructions: String?,
    ): SpeechClip = error("This fixture must not generate audio.")

    override suspend fun speak(
        text: String,
        voiceName: String,
        provider: String,
        model: String?,
        instructions: String?,
    ) = error("This fixture must not play audio.")

    override suspend fun play(id: String) {
        played = id
    }

    override suspend fun stop() = Unit

    override suspend fun rename(
        id: String,
        displayName: String,
    ) {
        clip = clip?.copy(displayName = displayName)
    }

    override suspend fun delete(id: String) {
        deletions++
        clip = null
    }

    override suspend fun clear() = Unit
}
