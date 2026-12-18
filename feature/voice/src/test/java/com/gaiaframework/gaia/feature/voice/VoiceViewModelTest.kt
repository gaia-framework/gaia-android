package com.gaiaframework.gaia.feature.voice

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceNavigation
import com.gaiaframework.gaia.core.domain.voice.VoiceRepository
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.ChatDefaults
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.RealtimeModel
import com.gaiaframework.gaia.core.model.RealtimeProvider
import com.gaiaframework.gaia.core.model.RealtimeVoice
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.voiceModels
import com.gaiaframework.gaia.core.realtime.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.realtime.VoiceSessionController
import com.gaiaframework.gaia.core.realtime.VoiceSessionMode
import com.gaiaframework.gaia.core.realtime.VoiceSessionState
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<RealtimeRepository>()
    private val settings = mockk<SettingsRepository>()
    private val sessions = mockk<VoiceSessionController>()

    @Test
    fun `subagents require both the app inspector and the call review and never opt translation in`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            every { sessions.start(any()) } just runs
            coEvery { settings.update(any()) } returns Unit
            val review = mockk<com.gaiaframework.gaia.core.domain.voice.VoiceCallReview>(relaxed = true)
            every { review.state } returns
                MutableStateFlow(
                    com.gaiaframework.gaia.core.domain.voice
                        .VoiceReviewState(),
                )
            every { review.supportsSubagents } returns true
            val model = VoiceViewModel(repository, settings, sessions, review = review)
            advanceUntilIdle()
            model.onAction(VoiceAction.Start(VoiceSessionMode.Call, supportsSubagents = true))
            advanceUntilIdle()
            verify { sessions.start(match { it.supportsSubagents }) }
            model.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            advanceUntilIdle()
            verify { sessions.start(match { !it.supportsSubagents && it.mode == VoiceSessionMode.Call }) }
            model.onAction(VoiceAction.Start(VoiceSessionMode.Translation, supportsSubagents = true))
            advanceUntilIdle()
            verify(exactly = 0) { sessions.start(match { it.supportsSubagents && it.mode == VoiceSessionMode.Translation }) }
            every { review.supportsSubagents } returns false
            model.onAction(VoiceAction.Start(VoiceSessionMode.Call, supportsSubagents = true))
            advanceUntilIdle()
            verify(exactly = 1) { sessions.start(match { it.supportsSubagents }) }
        }

    @Test
    fun `disabled persisted provider falls back to enabled provider defaults`() =
        runTest(mainDispatcherRule.dispatcher) {
            every { sessions.state } returns MutableStateFlow(VoiceSessionState())
            coEvery { repository.providers() } returns
                listOf(provider("disabled", false), provider("enabled", true))
            every { settings.settings } returns
                MutableStateFlow(
                    AppSettings(
                        realtimeProvider = "disabled",
                        realtimeModel = "disabled-model",
                        realtimeVoice = "disabled-voice",
                    ),
                )

            val viewModel = VoiceViewModel(repository, settings, sessions)
            advanceUntilIdle()

            assertEquals("enabled", viewModel.state.value.selectedProvider)
            assertEquals("enabled-model", viewModel.state.value.selectedModel)
            assertEquals("enabled-voice", viewModel.state.value.selectedVoice)
            assertFalse(viewModel.state.value.loading)
        }

    @Test
    fun `inline call requires a conversation before starting service`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            val viewModel = VoiceViewModel(repository, settings, sessions)
            advanceUntilIdle()

            viewModel.onAction(VoiceAction.Start(VoiceSessionMode.Inline))

            assertEquals("Choose a conversation for an inline call.", viewModel.state.value.error)
            verify(exactly = 0) { sessions.start(any()) }
        }

    @Test
    fun `call start trims session values and persists selected realtime settings`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            every { sessions.start(any()) } just runs
            coEvery { settings.update(any()) } returns Unit
            val viewModel = VoiceViewModel(repository, settings, sessions)
            advanceUntilIdle()

            viewModel.onAction(VoiceAction.InstructionsChanged(" Calm "))
            viewModel.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            advanceUntilIdle()

            verify(exactly = 1) {
                sessions.start(
                    VoiceSessionConfiguration(
                        provider = "enabled",
                        mode = VoiceSessionMode.Call,
                        model = "enabled-model",
                        voice = "enabled-voice",
                        instructions = "Calm",
                    ),
                )
            }
            coVerify(exactly = 1) {
                settings.update(
                    match {
                        it.realtimeProvider == "enabled" &&
                            it.realtimeModel == "enabled-model" &&
                            it.realtimeVoice == "enabled-voice" &&
                            it.instructions == " Calm "
                    },
                )
            }
        }

    @Test
    fun `translation start sends a supported language code`() =
        runTest(mainDispatcherRule.dispatcher) {
            every { sessions.state } returns MutableStateFlow(VoiceSessionState())
            coEvery { repository.providers() } returns
                listOf(provider("enabled", true), provider("openai", true))
            every { settings.settings } returns MutableStateFlow(AppSettings(realtimeProvider = "enabled"))
            every { sessions.start(any()) } just runs
            coEvery { settings.update(any()) } returns Unit
            val viewModel = VoiceViewModel(repository, settings, sessions)
            advanceUntilIdle()

            viewModel.onAction(VoiceAction.Start(VoiceSessionMode.Translation))
            advanceUntilIdle()

            verify(exactly = 1) {
                sessions.start(
                    match {
                        it.mode == VoiceSessionMode.Translation &&
                            it.targetLanguage == "es" &&
                            it.provider == "openai" &&
                            it.model == null
                    },
                )
            }
        }

    @Test
    fun `translation start explains when OpenAI is unavailable`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            val viewModel = VoiceViewModel(repository, settings, sessions)
            advanceUntilIdle()

            viewModel.onAction(VoiceAction.Start(VoiceSessionMode.Translation))

            assertEquals("OpenAI realtime translation is unavailable.", viewModel.state.value.error)
            verify(exactly = 0) { sessions.start(any()) }
        }

    @Test
    fun navigationOnlyRetainsCallsWithCompanionControlsAndExplicitHangupStillStops() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            val navigation = VoiceNavigation()
            every { sessions.state } returns MutableStateFlow(VoiceSessionState())
            every { sessions.navigation } returns navigation
            every { sessions.stop() } just runs
            val model = VoiceViewModel(repository, settings, sessions)
            advanceUntilIdle()
            model.onAction(VoiceAction.LeaveScreen)
            navigation.minimizedControlsAvailable = true
            model.onAction(VoiceAction.LeaveScreen)
            verify(exactly = 1) { sessions.stop() }
            model.onAction(VoiceAction.Stop)
            verify(exactly = 2) { sessions.stop() }
        }

    @Test
    fun completedTranslationCanBeClearedAfterStoppingAudio() =
        runTest {
            stubEnabledProvider()
            val voice =
                MutableStateFlow(
                    VoiceSessionState(mode = VoiceSessionMode.Translation, sourceTranscript = "Hello", translatedTranscript = "Hola"),
                )
            every { sessions.state } returns voice
            every { sessions.stop() } answers { voice.value = VoiceSessionState() }
            val model = VoiceViewModel(repository, settings, sessions)
            advanceUntilIdle()
            model.onAction(VoiceAction.Stop)
            assertEquals(TranslationText("Hello", "Hola"), model.state.value.completedTranslation)
            model.onAction(VoiceAction.ClearTranslation)
            assertEquals(null, model.state.value.completedTranslation)
        }

    @Test fun standaloneCallsRespectFreshDefaultAndInlineCallsResolveOnlyTheirExactOwner() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            val tools = listOf("find_work", "review_situations", "get_briefing", "web_search")
            every { settings.settings } returns MutableStateFlow(AppSettings(realtimeProvider = "enabled", selectedToolFunctions = tools))
            every { sessions.start(any()) } just runs
            coEvery { settings.update(any()) } returns Unit
            val conversations = mockk<ConversationRepository>()
            val selected = mockk<ConversationSummary>()
            every { selected.id } returns "selected"
            every { selected.fresh } returns false
            coEvery { conversations.conversation(any()) } returns selected
            coEvery { conversations.chatDefaults() } returns ChatDefaults(true, true)
            val model = VoiceViewModel(repository, settings, sessions, conversations = conversations)
            advanceUntilIdle()
            model.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            advanceUntilIdle()
            verify { sessions.start(match { it.conversationId == null && it.toolNames == listOf("web_search") }) }
            model.onAction(VoiceAction.ConversationChanged("selected"))
            model.onAction(VoiceAction.Start(VoiceSessionMode.Inline))
            advanceUntilIdle()
            verify { sessions.start(match { it.conversationId == "selected" && it.toolNames == tools }) }
            model.onAction(VoiceAction.ConversationChanged("different"))
            model.onAction(VoiceAction.Start(VoiceSessionMode.Inline))
            advanceUntilIdle()
            verify { sessions.start(match { it.conversationId == "different" && it.toolNames == listOf("web_search") }) }
        }

    @Test fun stoppedPolicyReadCannotStartCaptureAndTimeoutNeverExpandsTools() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            val selection = AppSettings(realtimeProvider = "enabled", selectedToolFunctions = listOf("find_work"))
            every { settings.settings } returns MutableStateFlow(selection)
            every { sessions.start(any()) } just runs
            every { sessions.stop() } just runs
            coEvery { settings.update(any()) } returns Unit
            val conversations = mockk<ConversationRepository>()
            val response = CompletableDeferred<ChatDefaults>()
            coEvery { conversations.chatDefaults() } coAnswers { response.await() }
            val model = VoiceViewModel(repository, settings, sessions, conversations = conversations)
            advanceUntilIdle()
            model.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            runCurrent()
            model.onAction(VoiceAction.Stop)
            advanceUntilIdle()
            verify(exactly = 0) { sessions.start(any()) }
            model.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            advanceUntilIdle()
            verify(exactly = 1) { sessions.start(match { it.toolNames == emptyList<String>() }) }
        }

    private fun stubEnabledProvider() {
        every { sessions.state } returns MutableStateFlow(VoiceSessionState())
        coEvery { repository.providers() } returns listOf(provider("enabled", true))
        every { settings.settings } returns MutableStateFlow(AppSettings(realtimeProvider = "enabled"))
    }

    @Test
    fun `catalog retains realtime default and routes Live by capability while preserving reasoning model`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            val catalog = mockk<VoiceRepository>()
            val live =
                VoiceModel(
                    "stable-live",
                    "Live voice",
                    "enabled",
                    "voice-next",
                    runtime = "live",
                    protocolVersion = 1,
                    websocketRoute = "/live",
                    configured = true,
                    defaultVoice = "marin",
                    voices = listOf(RealtimeVoice("marin", "Marin", null, null, null)),
                )
            coEvery { catalog.models() } returns provider("enabled", true).voiceModels() + live
            every { sessions.start(any()) } just runs
            coEvery { settings.update(any()) } returns Unit
            val viewModel = VoiceViewModel(repository, settings, sessions, catalog)
            advanceUntilIdle()

            assertEquals("enabled-model", viewModel.state.value.selectedModel)
            viewModel.onAction(VoiceAction.SelectModel("voice-next"))
            assertEquals("marin", viewModel.state.value.selectedVoice)
            viewModel.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            advanceUntilIdle()
            verify { sessions.start(match { it.runtime == "live" && it.catalogModelId == "stable-live" && it.voice == "marin" }) }
            coVerify { settings.update(match { it.model == AppSettings().model }) }
        }

    @Test
    fun `Azure managed Live uses its own catalog entry even without a legacy provider`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            val catalog = mockk<VoiceRepository>()
            val azure =
                VoiceModel(
                    id = "azure:gpt-live-1.1",
                    displayName = "GPT Live",
                    provider = "azure",
                    providerModel = "gpt-live-1.1",
                    runtime = "live",
                    protocolVersion = 1,
                    websocketRoute = "/live",
                    configured = true,
                    defaultVoice = "marin",
                    voices = listOf(RealtimeVoice("marin", "Marin", null, null, null)),
                )
            coEvery { catalog.models() } returns listOf(azure.copy(id = "openai:gpt-live-1.1", provider = "openai"), azure)
            every { settings.settings } returns MutableStateFlow(AppSettings(realtimeProvider = "azure", realtimeModel = "gpt-live-1.1"))
            every { sessions.start(any()) } just runs
            coEvery { settings.update(any()) } returns Unit
            val viewModel = VoiceViewModel(repository, settings, sessions, catalog)
            advanceUntilIdle()
            assertEquals(azure, viewModel.state.value.model)
            viewModel.onAction(VoiceAction.SelectProvider("openai"))
            assertEquals(
                "openai:gpt-live-1.1",
                viewModel.state.value.model
                    ?.id,
            )
            viewModel.onAction(VoiceAction.SelectProvider("azure"))
            assertEquals(azure, viewModel.state.value.model)
            coEvery { repository.providers() } throws IllegalStateException("Missing legacy defaults")
            viewModel.onAction(VoiceAction.Refresh)
            advanceUntilIdle()
            assertEquals(azure, viewModel.state.value.model)
            viewModel.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            advanceUntilIdle()
            verify { sessions.start(match { it.provider == "azure" && it.catalogModelId == azure.id && it.runtime == "live" }) }
            viewModel.onAction(VoiceAction.Start(VoiceSessionMode.Translation))
            advanceUntilIdle()
            assertEquals("OpenAI realtime translation is unavailable.", viewModel.state.value.error)
        }

    @Test
    fun `a model name containing live does not select Live protocol`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            val catalog = mockk<VoiceRepository>()
            val legacy = provider("enabled", true).voiceModels().single().copy(providerModel = "gemini-live-realtime")
            coEvery { catalog.models() } returns listOf(legacy)
            every { sessions.start(any()) } just runs
            coEvery { settings.update(any()) } returns Unit
            val viewModel = VoiceViewModel(repository, settings, sessions, catalog)
            advanceUntilIdle()
            viewModel.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            advanceUntilIdle()
            verify { sessions.start(match { it.runtime == "realtime" && it.catalogModelId == null }) }
        }

    @Test
    fun liveDelegationSelectionAppliesToStandaloneCalls() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            val catalog = mockk<VoiceRepository>()
            val muse =
                VoiceModel(
                    "meta:muse-realtime-voice-1.0",
                    "Muse Realtime Voice",
                    "meta",
                    "muse-realtime-voice-1.0",
                    runtime = "live",
                    protocolVersion = 1,
                    websocketRoute = "/live",
                    configured = true,
                    defaultVoice = "jade",
                    voices = listOf(RealtimeVoice("jade", "Jade", null, null, null)),
                    delegationModes = listOf("client", "responses"),
                )
            coEvery { catalog.models() } returns listOf(muse)
            every { sessions.start(any()) } just runs
            coEvery { settings.update(any()) } returns Unit
            val model = VoiceViewModel(repository, settings, sessions, catalog)
            advanceUntilIdle()

            model.onAction(VoiceAction.SelectProvider("meta"))
            model.onAction(VoiceAction.SelectDelegation("responses"))
            model.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            advanceUntilIdle()

            verify { sessions.start(match { it.catalogModelId == muse.id && it.delegationMode == "responses" }) }
            model.onAction(VoiceAction.SelectProvider("enabled"))
            assertEquals(null, model.state.value.delegationMode)
        }

    @Test
    fun standaloneCallsRespectOpenAiSelectionsWhenReturningFromAnotherProvider() =
        runTest(mainDispatcherRule.dispatcher) {
            val openai = provider("openai", true)
            val azure = provider("azure", true)
            val realtime = openai.voiceModels().single()
            val live =
                realtime.copy(
                    id = "openai:gpt-live-1.2",
                    providerModel = "gpt-live-1.2",
                    runtime = "live",
                    protocolVersion = 1,
                    websocketRoute = "/live",
                    isDefault = true,
                )
            val previous = live.copy(id = "openai:gpt-live-1.1", providerModel = "gpt-live-1.1", isDefault = false)
            val catalog = mockk<VoiceRepository>()
            coEvery { repository.providers() } returns listOf(openai, azure)
            coEvery { catalog.models() } returns listOf(realtime, previous, live) + azure.voiceModels()
            val saved = MutableStateFlow(AppSettings())
            every { sessions.state } returns MutableStateFlow(VoiceSessionState())
            every { settings.settings } returns saved
            val model = VoiceViewModel(repository, settings, sessions, catalog)
            advanceUntilIdle()
            assertEquals(live, model.state.value.model)

            model.onAction(VoiceAction.SelectModel(realtime.providerModel))
            model.onAction(VoiceAction.SelectProvider("openai"))
            assertEquals(realtime, model.state.value.model)

            saved.value = AppSettings(realtimeModel = previous.providerModel)
            model.onAction(VoiceAction.Refresh)
            advanceUntilIdle()
            assertEquals(previous, model.state.value.model)
            model.onAction(VoiceAction.SelectProvider("azure"))
            assertEquals(azure.defaultModel, model.state.value.selectedModel)
            model.onAction(VoiceAction.SelectProvider("openai"))
            assertEquals(previous, model.state.value.model)
        }

    @Test
    fun liveOnlyCatalogUsesTheServerDefaultAndSelectsPerModelVoices() =
        runTest(mainDispatcherRule.dispatcher) {
            stubEnabledProvider()
            coEvery { repository.providers() } returns emptyList()
            val catalog = mockk<VoiceRepository>()
            val live =
                VoiceModel(
                    "google:gemini-live-1",
                    "Gemini Live 1",
                    "google",
                    "gemini-live-1",
                    runtime = "live",
                    protocolVersion = 1,
                    websocketRoute = "/live",
                    configured = true,
                    defaultVoice = "Kore",
                    voices = listOf(RealtimeVoice("Kore", "Kore", null, null, null)),
                    isDefault = true,
                    continuousVideo = true,
                    delegationModes = listOf("client"),
                )
            val duplex =
                live.copy(
                    id = "google:gemini-live-duplex-1",
                    providerModel = "gemini-live-duplex-1",
                    displayName = "Duplex",
                    isDefault = false,
                    textContext = false,
                    defaultVoice = "Puck",
                    voices = listOf(RealtimeVoice("Puck", "Puck", null, null, null)),
                )
            coEvery { catalog.models() } returns listOf(duplex, live)
            every { sessions.start(any()) } just runs
            coEvery { settings.update(any()) } returns Unit
            val model = VoiceViewModel(repository, settings, sessions, catalog)
            advanceUntilIdle()

            assertEquals(live, model.state.value.model)
            assertEquals("Kore", model.state.value.selectedVoice)
            model.onAction(VoiceAction.SelectModel(duplex.providerModel))
            assertEquals(duplex, model.state.value.model)
            assertEquals("Puck", model.state.value.selectedVoice)
            model.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            advanceUntilIdle()
            verify { sessions.start(match { it.runtime == "live" && it.catalogModelId == duplex.id && it.voice == "Puck" }) }
        }

    private fun provider(
        name: String,
        enabled: Boolean,
    ) = RealtimeProvider(
        name = name,
        enabled = enabled,
        defaultModel = "$name-model",
        models = listOf(RealtimeModel(id = "$name-model", displayName = "$name model")),
        defaultVoice = "$name-voice",
        voices =
            listOf(
                RealtimeVoice(
                    id = "$name-voice",
                    displayName = "$name voice",
                    type = null,
                    tone = null,
                    description = null,
                ),
            ),
    )
}
