package com.gaiaframework.gaia.feature.settings

import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.domain.features.SystemStatusRepository
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationState
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationStatus
import com.gaiaframework.gaia.core.domain.voice.VoiceRepository
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.SpeechVoice
import com.gaiaframework.gaia.core.model.SystemAvailability
import com.gaiaframework.gaia.core.model.SystemStatus
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import com.gaiaframework.gaia.core.ui.NavigationRequest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @Test fun `pending navigation remains in ViewModel state until saving finishes or the user cancels`() =
        runTest(mainDispatcherRule.dispatcher) {
            every { repository.settings } returns MutableStateFlow(AppSettings())
            coEvery { statusRepository.check() } returns systemStatus()
            val saved = CompletableDeferred<Unit>()
            coEvery { repository.update(any()) } coAnswers { saved.await() }
            val vm =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                )
            advanceUntilIdle()
            vm.onAction(
                SettingsAction.Edit(
                    vm.state.value.settings
                        .copy(instructions = "Retained draft"),
                ),
            )
            vm.onAction(SettingsAction.LeaveRequested(NavigationRequest.Back))
            vm.onAction(SettingsAction.SaveAndLeave)
            runCurrent()
            assertTrue(vm.state.value.isSaving)
            assertFalse(vm.state.value.navigationReady)
            assertEquals(NavigationRequest.Back, vm.state.value.pendingNavigation)
            assertEquals(0, vm.state.value.awaitingSaveCompletion)
            saved.complete(Unit)
            advanceUntilIdle()
            assertTrue(vm.state.value.navigationReady)
            assertEquals(NavigationRequest.Back, vm.state.value.pendingNavigation)
            vm.onAction(SettingsAction.CancelLeaving)
            assertNull(vm.state.value.pendingNavigation)
            assertFalse(vm.state.value.navigationReady)
        }

    @Test fun `push failures can be retried without editing preferences`() =
        runTest(mainDispatcherRule.dispatcher) {
            every { repository.settings } returns MutableStateFlow(AppSettings())
            coEvery { statusRepository.check() } returns systemStatus()
            coEvery { repository.update(any()) } returns Unit
            val registration = MutableStateFlow(PushRegistrationState(PushRegistrationStatus.REGISTERED))
            every { pushRegistration.state } returns registration
            coEvery { pushRegistration.sync() } coAnswers {
                registration.value = PushRegistrationState(PushRegistrationStatus.ERROR)
                error("Unavailable")
            }
            val vm =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                )
            advanceUntilIdle()
            vm.onAction(SettingsAction.Save)
            advanceUntilIdle()
            assertFalse(vm.state.value.hasUnsavedChanges)
            assertTrue(vm.state.value.canSave)
            coEvery { pushRegistration.sync() } coAnswers {
                registration.value = PushRegistrationState(PushRegistrationStatus.DISABLED)
            }
            vm.onAction(SettingsAction.Save)
            vm.onAction(SettingsAction.Save)
            advanceUntilIdle()
            coVerify(exactly = 2) { pushRegistration.sync() }
            assertFalse(vm.state.value.canSave)
        }

    @Test fun `draft survives observed updates and failed saves while duplicate saves cannot overlap`() =
        runTest(mainDispatcherRule.dispatcher) {
            val settings = MutableStateFlow(AppSettings())
            every { repository.settings } returns settings
            coEvery { statusRepository.check() } returns systemStatus()
            val vm =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                )
            advanceUntilIdle()
            val draft =
                vm.state.value.settings
                    .copy(instructions = "Keep this draft")
            vm.onAction(SettingsAction.Edit(draft))
            assertTrue(vm.state.value.hasUnsavedChanges)
            settings.value = settings.value.copy(voice = "updated:voice")
            advanceUntilIdle()
            assertEquals(draft, vm.state.value.settings)
            coEvery { repository.update(draft) } throws IllegalStateException("private failure")
            vm.onAction(SettingsAction.Save)
            vm.onAction(SettingsAction.Save)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.update(draft) }
            assertEquals("Unable to save settings. Try again.", vm.state.value.saveError)
            assertEquals(draft, vm.state.value.settings)
            assertTrue(vm.state.value.hasUnsavedChanges)
            vm.onAction(SettingsAction.Discard)
            assertEquals(settings.value, vm.state.value.settings)
            assertFalse(vm.state.value.hasUnsavedChanges)
            vm.onAction(SettingsAction.Edit(draft))
            coEvery { repository.update(draft) } returns Unit
            vm.onAction(SettingsAction.Save)
            advanceUntilIdle()
            assertEquals(draft, vm.state.value.savedSettings)
            assertFalse(vm.state.value.hasUnsavedChanges)
        }

    @Test fun `model discovery retry preserves draft model and per model efforts until Save`() =
        runTest(mainDispatcherRule.dispatcher) {
            val saved = AppSettings(model = "retired", reasoningEffortsByModel = mapOf("retired" to "high"))
            every { repository.settings } returns MutableStateFlow(saved)
            coEvery { statusRepository.check() } returns systemStatus()
            val catalog = mockk<ImageCatalogRepository>()
            coEvery { catalog.discover() } throws IllegalStateException("private transport detail")
            val vm =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                    catalog,
                )
            advanceUntilIdle()
            assertFalse(vm.state.value.modelCatalogLoading)
            assertTrue(vm.state.value.imageCatalog.discoveryFailed)
            assertEquals(saved, vm.state.value.settings)
            val draft = saved.copy(model = "current", reasoningEffortsByModel = saved.reasoningEffortsByModel + ("current" to "low"))
            vm.onAction(SettingsAction.Edit(draft))
            val discovered =
                ImageCatalog(
                    chatModels =
                        listOf(
                            com.gaiaframework.gaia.core.model
                                .CatalogModel("current", "Current", "llm"),
                        ),
                )
            coEvery { catalog.discover() } returns discovered
            vm.onAction(SettingsAction.ReloadModelCatalog)
            advanceUntilIdle()
            assertEquals(discovered, vm.state.value.imageCatalog)
            assertEquals(draft, vm.state.value.settings)
            coVerify(exactly = 0) { repository.update(any()) }
            coEvery { repository.update(draft) } returns Unit
            vm.onAction(SettingsAction.Save)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.update(draft) }
        }

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<SettingsRepository>()
    private val statusRepository = mockk<SystemStatusRepository>()
    private val pushRegistration = mockk<PushRegistrationCoordinator>(relaxed = true)

    private val realtime = mockk<RealtimeRepository>()
    private val speech = mockk<SpeechRepository>()
    private val voice = mockk<VoiceRepository>()

    @Before
    fun setUp() {
        coEvery { realtime.providers() } returns emptyList()
        coEvery { speech.voices() } returns emptyList()
        coEvery { voice.models() } returns emptyList()
        every { pushRegistration.state } returns
            MutableStateFlow(PushRegistrationState(PushRegistrationStatus.REGISTERED))
    }

    @Test
    fun `tool selection edits remain a draft until explicit save and preserve unrelated settings`() =
        runTest(mainDispatcherRule.dispatcher) {
            val initial = AppSettings(model = "keep-model", selectedToolFunctions = listOf("unavailable"))
            every { repository.settings } returns MutableStateFlow(initial)
            coEvery { statusRepository.check() } returns systemStatus()
            val viewModel =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                )
            advanceUntilIdle()
            val draft = initial.copy(selectedToolFunctions = initial.selectedToolFunctions + "calculate")
            viewModel.onAction(SettingsAction.Edit(draft))
            advanceUntilIdle()
            coVerify(exactly = 0) { repository.update(any()) }
            assertEquals(draft, viewModel.state.value.settings)
            coEvery { repository.update(draft) } returns Unit
            viewModel.onAction(SettingsAction.Save)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.update(draft) }
        }

    @Test
    fun `configuration settings and status form initial state`() =
        runTest(mainDispatcherRule.dispatcher) {
            val settings = MutableStateFlow(AppSettings(model = "model-one"))
            val status = systemStatus()
            coEvery { statusRepository.check() } returns status
            io.mockk.every { repository.settings } returns settings

            val viewModel =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                )
            advanceUntilIdle()

            assertFalse(viewModel.state.value.isLoading)
            assertFalse(viewModel.state.value.isCheckingStatus)
            assertEquals("model-one", viewModel.state.value.settings.model)
            assertEquals("development", viewModel.state.value.environment)
            assertEquals("https://api.example.test/v1", viewModel.state.value.apiBaseUrl)
            assertEquals(status, viewModel.state.value.systemStatus)
            assertEquals(PushRegistrationStatus.REGISTERED, viewModel.state.value.pushRegistration.status)
        }

    @Test
    fun `save distinguishes a push registration failure from settings persistence`() =
        runTest(mainDispatcherRule.dispatcher) {
            val settings = AppSettings()
            every { repository.settings } returns MutableStateFlow(settings)
            coEvery { statusRepository.check() } returns systemStatus()
            coEvery { repository.update(settings) } returns Unit
            coEvery { pushRegistration.sync() } throws IllegalStateException("provider unavailable")
            val viewModel =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                )
            advanceUntilIdle()

            viewModel.onAction(SettingsAction.Save)
            advanceUntilIdle()

            assertEquals("Settings saved, but push registration needs attention.", viewModel.state.value.message)
            assertFalse(viewModel.state.value.isSaving)
        }

    @Test
    fun `save persists edited settings and reconciles push registration`() =
        runTest(mainDispatcherRule.dispatcher) {
            val initial = AppSettings()
            val edited = initial.copy(model = "model-two", pushNotificationsEnabled = false)
            io.mockk.every { repository.settings } returns MutableStateFlow(initial)
            coEvery { statusRepository.check() } returns systemStatus()
            coEvery { repository.update(edited) } returns Unit
            val viewModel =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                )
            advanceUntilIdle()

            viewModel.onAction(SettingsAction.Edit(edited))
            viewModel.onAction(SettingsAction.Save)
            advanceUntilIdle()

            coVerify(exactly = 1) { repository.update(edited) }
            coVerify(exactly = 1) { pushRegistration.sync() }
            assertEquals("Settings saved on this device.", viewModel.state.value.message)
            assertFalse(viewModel.state.value.isSaving)
        }

    @Test
    fun `failed status check clears stale status and exposes safe error`() =
        runTest(mainDispatcherRule.dispatcher) {
            io.mockk.every { repository.settings } returns MutableStateFlow(AppSettings())
            coEvery { statusRepository.check() } throws IllegalStateException("<html>Gateway error</html>")
            val viewModel =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                )
            advanceUntilIdle()

            assertNull(viewModel.state.value.systemStatus)
            assertEquals("Unable to reach GAIA. Check your connection and try again.", viewModel.state.value.statusError)
            assertFalse(viewModel.state.value.isCheckingStatus)
        }

    @Test
    fun `failed image discovery leaves settings status and save functional`() =
        runTest(mainDispatcherRule.dispatcher) {
            val settings = MutableStateFlow(AppSettings())
            every { repository.settings } returns settings
            coEvery { statusRepository.check() } returns systemStatus()
            val catalog = mockk<ImageCatalogRepository>()
            coEvery { catalog.discover() } throws IllegalStateException("private transport detail")
            val viewModel =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                    catalog,
                )
            advanceUntilIdle()
            assertTrue(viewModel.state.value.imageCatalog.discoveryFailed)
            val status = viewModel.state.value.systemStatus
            assertEquals(SystemAvailability.READY, status?.availability)
            assertNull(viewModel.state.value.message)
            val edited = settings.value.copy(model = "model-two")
            settings.value = edited
            coEvery { repository.update(edited) } returns Unit
            advanceUntilIdle()
            assertEquals(edited, viewModel.state.value.settings)
            viewModel.onAction(SettingsAction.Save)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.update(edited) }
        }

    @Test
    fun `cancelled image discovery does not cancel sibling settings observation`() =
        runTest(mainDispatcherRule.dispatcher) {
            val settings = MutableStateFlow(AppSettings())
            every { repository.settings } returns settings
            coEvery { statusRepository.check() } returns systemStatus()
            val catalog = mockk<ImageCatalogRepository>()
            coEvery { catalog.discover() } throws kotlinx.coroutines.CancellationException("navigation")
            val viewModel =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                    catalog,
                )
            advanceUntilIdle()
            settings.value = settings.value.copy(model = "model-three")
            advanceUntilIdle()
            assertEquals("model-three", viewModel.state.value.settings.model)
            assertNull(viewModel.state.value.message)
        }

    @Test
    fun `voice discovery filters incompatible models without rewriting saved choices`() =
        runTest(mainDispatcherRule.dispatcher) {
            val saved = AppSettings(voice = "old:voice", realtimeModel = "retired-model", realtimeVoice = "retired-voice")
            every { repository.settings } returns MutableStateFlow(saved)
            coEvery { statusRepository.check() } returns systemStatus()
            val supported = VoiceModel("openai:current", "Current", "openai", "current", configured = true)
            coEvery { voice.models() } returns
                listOf(supported, supported.copy(id = "disabled", configured = false), supported.copy(id = "future", runtime = "future"))
            val viewModel =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                )
            advanceUntilIdle()

            assertEquals(listOf(supported), viewModel.state.value.voiceCatalog.models)
            assertEquals(saved, viewModel.state.value.settings)
            assertNull(
                viewModel.state.value.voiceCatalog
                    .selectedModel(saved),
            )
            coVerify(exactly = 0) { repository.update(any()) }
        }

    @Test
    fun `speech discovery failure and retry preserve settings and independent realtime options`() =
        runTest(mainDispatcherRule.dispatcher) {
            val saved = AppSettings(voice = "saved:voice")
            every { repository.settings } returns MutableStateFlow(saved)
            coEvery { statusRepository.check() } returns systemStatus()
            coEvery { speech.voices() } throws IllegalStateException("private transport details")
            val viewModel =
                SettingsViewModel(
                    repository,
                    statusRepository,
                    pushRegistration,
                    configuration(),
                    SettingsVoiceCatalogLoader(realtime, speech, voice),
                )
            advanceUntilIdle()

            assertTrue(viewModel.state.value.voiceCatalog.speechFailed)
            assertFalse(viewModel.state.value.voiceCatalog.realtimeFailed)
            assertFalse(viewModel.state.value.voiceCatalog.realtimeLoading)
            val edited = saved.copy(instructions = "Keep this draft")
            viewModel.onAction(SettingsAction.Edit(edited))
            val available = SpeechVoice("opaque-id", "Kore", "google", null, "en")
            coEvery { speech.voices() } returns listOf(available)
            viewModel.onAction(SettingsAction.ReloadVoiceCatalog)
            advanceUntilIdle()

            assertFalse(viewModel.state.value.voiceCatalog.speechFailed)
            assertEquals(listOf(available), viewModel.state.value.voiceCatalog.speechVoices)
            assertEquals(edited, viewModel.state.value.settings)
            coVerify(exactly = 0) { repository.update(any()) }
        }

    private fun configuration() =
        EnvironmentConfiguration(
            name = "development",
            apiBaseUrl = "https://api.example.test/v1",
            webBaseUrl = "https://chat.example.test",
            oauthClientId = "gaia-android",
            oauthCallbackUrl = "https://chat.example.test/oauth/native/android/callback",
            accountAccessCallbackUrl = "https://chat.example.test/account-access/native/android/callback",
            integrationCallbackUrl = "https://chat.example.test/integrations/native/android/callback",
        )

    private fun systemStatus() =
        SystemStatus(
            availability = SystemAvailability.READY,
            httpStatus = 200,
            version = "1",
            latencyMillis = 5,
            checkedAtEpochMillis = 1,
        )
}
