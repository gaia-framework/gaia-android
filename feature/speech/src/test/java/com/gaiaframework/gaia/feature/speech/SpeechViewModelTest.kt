package com.gaiaframework.gaia.feature.speech

import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.model.SpeechClip
import com.gaiaframework.gaia.core.model.SpeechModel
import com.gaiaframework.gaia.core.model.SpeechVoice
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<SpeechRepository>()
    private val playback = MutableStateFlow(false)

    @Before
    fun configureDiscovery() {
        every { repository.playbackActive } returns playback
        coEvery { repository.models() } returns listOf(SpeechModel("model", "provider", "Test model"))
        coEvery { repository.modelPreferences() } returns emptyMap()
        coEvery { repository.selectModel(any(), any()) } returns Unit
    }

    @Test
    fun `refresh selects the first voice without overriding a later selection`() =
        runTest(mainDispatcherRule.dispatcher) {
            val first = voice("one")
            val second = voice("two")
            coEvery { repository.voices() } returns listOf(first, second)
            coEvery { repository.clips() } returns emptyList()
            val viewModel = SpeechViewModel(repository)
            advanceUntilIdle()
            assertEquals("one", viewModel.state.value.selectedVoiceId)

            viewModel.onAction(SpeechAction.SelectVoice("two"))
            viewModel.onAction(SpeechAction.Refresh)
            advanceUntilIdle()
            assertEquals("two", viewModel.state.value.selectedVoiceId)
        }

    @Test
    fun `generate requires an available selected voice`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.voices() } returns emptyList()
            coEvery { repository.clips() } returns emptyList()
            val viewModel = SpeechViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(SpeechAction.Generate)

            assertEquals("Choose a GAIA voice first.", viewModel.state.value.errorMessage)
            coVerify(exactly = 0) { repository.synthesize(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `generate forwards configured synthesis fields and refreshes clips`() =
        runTest(mainDispatcherRule.dispatcher) {
            val voice = voice("one")
            val generated = clip("generated")
            coEvery { repository.voices() } returns listOf(voice)
            coEvery { repository.clips() } returnsMany listOf(emptyList(), listOf(generated))
            coEvery {
                repository.synthesize(
                    text = "Hello",
                    voiceName = "Voice one",
                    provider = "provider",
                    model = "model",
                    instructions = "Calm",
                )
            } returns generated
            val viewModel = SpeechViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(SpeechAction.SetText("Hello"))
            viewModel.onAction(SpeechAction.SetModel("model"))
            viewModel.onAction(SpeechAction.SetInstructions("Calm"))
            viewModel.onAction(SpeechAction.Generate)
            advanceUntilIdle()

            assertEquals(listOf(generated), viewModel.state.value.clips)
            assertFalse(viewModel.state.value.isGenerating)
        }

    @Test
    fun `model selection without an available provider cannot persist an empty key`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.voices() } returns emptyList()
            coEvery { repository.clips() } returns emptyList()
            val viewModel = SpeechViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(SpeechAction.SetModel(""))
            advanceUntilIdle()

            assertEquals(emptyMap<String, String>(), viewModel.state.value.modelPreferences)
            coVerify(exactly = 0) { repository.selectModel(any(), any()) }
        }

    @Test
    fun `provider default clears its selection without changing another provider`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.voices() } returns listOf(voice("one"))
            coEvery { repository.clips() } returns emptyList()
            coEvery { repository.modelPreferences() } returns mapOf("provider" to "model", "other" to "other-model")
            val viewModel = SpeechViewModel(repository)
            advanceUntilIdle()

            assertEquals("model", viewModel.state.value.model)
            viewModel.onAction(SpeechAction.SetModel(""))
            advanceUntilIdle()

            assertEquals("", viewModel.state.value.model)
            assertEquals(mapOf("other" to "other-model"), viewModel.state.value.modelPreferences)
            coVerify(exactly = 1) { repository.selectModel("provider", "") }
        }

    @Test
    fun `playback controls follow repository completion and failure state`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.voices() } returns emptyList()
            coEvery { repository.clips() } returns emptyList()
            val viewModel = SpeechViewModel(repository)
            advanceUntilIdle()
            assertFalse(viewModel.state.value.playbackActive)

            playback.value = true
            advanceUntilIdle()
            assertEquals(true, viewModel.state.value.playbackActive)
            playback.value = false
            advanceUntilIdle()
            assertFalse(viewModel.state.value.playbackActive)
        }

    private fun voice(id: String) =
        SpeechVoice(
            id = id,
            name = "Voice $id",
            provider = "provider",
            description = null,
            language = "en",
        )

    private fun clip(id: String) =
        SpeechClip(
            id = id,
            displayName = "Clip $id",
            voiceName = "Voice one",
            provider = "provider",
            textPreview = "Hello",
            createdAtEpochMillis = 1,
            durationMillis = 2,
            exportUri = "content://gaia/$id",
        )
}
