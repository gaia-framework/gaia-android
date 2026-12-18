package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceNavigation
import com.gaiaframework.gaia.core.domain.voice.VoiceRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.RealtimeProvider
import com.gaiaframework.gaia.core.model.RealtimeVoice
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.WorkUpdates
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatVoiceDefaultsTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    @Test fun policyChangesStopOnlyTheirActiveCallAndPreventRestartUntilConfirmed() {
        val sessions = mockk<VoiceSessions>(relaxed = true)
        val state = ChatsUiState(selectedConversationId = "current", savingFreshId = "current")
        val call = VoiceSessionState(connection = VoiceConnectionState.ACTIVE, conversationId = "current")
        every { sessions.state } returns MutableStateFlow(call)
        val coordinator = ChatVoiceCoordinator(sessions)
        coordinator.beforePolicyChange("other")
        verify(exactly = 0) { sessions.stop() }
        coordinator.beforePolicyChange("current")
        verify(exactly = 1) { sessions.stop() }
        assertEquals(false, sessions.startInlineVoice(state))
        verify(exactly = 0) { sessions.start(any()) }
    }

    @Test fun aRemotePolicyChangeFencesAudioEvenWhenAnotherChatIsVisible() {
        val sessions = mockk<VoiceSessions>(relaxed = true)
        val call = VoiceSessionState(connection = VoiceConnectionState.ACTIVE, conversationId = "owner")
        every { sessions.state } returns MutableStateFlow(call)
        val coordinator = ChatVoiceCoordinator(sessions)
        val chat = ConversationSummary("owner", "Work", "model", null, null, false, null, null, null, null, fresh = false)
        coordinator.onPoliciesRefreshed(listOf(chat), listOf(chat.copy(title = "New name")))
        coordinator.onPoliciesRefreshed(listOf(chat), listOf(chat.copy(id = "other", fresh = true)))
        verify(exactly = 0) { sessions.stop() }
        coordinator.onPoliciesRefreshed(listOf(chat), listOf(chat.copy(workUpdates = WorkUpdates.OnRequest)))
        coordinator.onPoliciesRefreshed(listOf(chat), listOf(chat.copy(fresh = true)))
        verify(exactly = 2) { sessions.stop() }
    }

    @Test fun selectingTheCurrentPolicyNeverStartsAnUpdateOrEndsACall() {
        val current = ChatsUiState(selectedConversationId = "owner", fresh = true)
        assertEquals(ChatReduction(current), reduceChatFresh(current, true))
    }

    @Test fun navigationRequiresRetainedCallControls() {
        val sessions = mockk<VoiceSessions>(relaxed = true)
        val navigation = VoiceNavigation()
        val state = ChatsUiState(selectedConversationId = "chat")
        val session = VoiceSessionState(connection = VoiceConnectionState.ACTIVE, conversationId = "chat")
        every { sessions.state } returns MutableStateFlow(session)
        every { sessions.navigation } returns navigation
        val coordinator = ChatVoiceCoordinator(sessions)
        coordinator.beforeNavigation(ChatsAction.BackToList, state)
        navigation.minimizedControlsAvailable = true
        coordinator.beforeNavigation(ChatsAction.BackToList, state)
        verify(exactly = 1) { sessions.stop() }
    }

    @Test fun freshInlineCallsOmitRetainedWorkWithoutExpandingAnExplicitSelection() {
        val sessions = mockk<VoiceSessions>(relaxed = true)
        val tools = listOf("propose_routine", "find_work", "get_insight_briefing", "memory", "search_conversations", "knowledgeGraph")
        val state =
            ChatsUiState(
                selectedConversationId = "conversation",
                selectedToolFunctions = tools,
                voiceModels = listOf(model("chosen", "voice").copy(runtime = "live", protocolVersion = 1, websocketRoute = "/live")),
                realtimeModel = "chosen",
            )
        sessions.startInlineVoice(state.copy(fresh = true))
        sessions.startInlineVoice(state)
        verify(exactly = 2) { sessions.start(match { it.toolNames == emptyList<String>() }) }
        sessions.startInlineVoice(state.copy(fresh = false))
        verify { sessions.start(match { it.toolNames == tools && it.runtime == "live" }) }
    }

    @Test fun inlineSubagentCapabilityDefaultsOffAndUsesTheReviewedStartConfiguration() {
        val sessions = mockk<VoiceSessions>(relaxed = true)
        val state =
            ChatsUiState(selectedConversationId = "conversation", voiceModels = listOf(model("chosen", "voice")), realtimeModel = "chosen")
        sessions.startInlineVoice(state)
        verify { sessions.start(match { !it.supportsSubagents }) }
        sessions.startInlineVoice(state, false)
        verify(exactly = 2) { sessions.start(match { !it.supportsSubagents }) }
        sessions.startInlineVoice(state, true)
        verify(exactly = 1) { sessions.start(match { it.supportsSubagents }) }
    }

    @Test fun deletingOnlyTheMinimizedCallOwnerStopsCapture() {
        val sessions = mockk<VoiceSessions>(relaxed = true)
        val voice = MutableStateFlow(VoiceSessionState(connection = VoiceConnectionState.ACTIVE, conversationId = "owner"))
        every { sessions.state } returns voice
        every { sessions.navigation } returns VoiceNavigation().apply { minimizedControlsAvailable = true }
        val coordinator = ChatVoiceCoordinator(sessions)

        fun delete(candidate: String) {
            val chat = mockk<ConversationSummary>()
            every { chat.id } returns candidate
            coordinator.beforeNavigation(ChatsAction.ConfirmDelete, ChatsUiState(selectedConversationId = "other", deleteCandidate = chat))
        }
        delete("other")
        verify(exactly = 0) { sessions.stop() }
        delete("owner")
        verify(exactly = 1) { sessions.stop() }
        voice.value = voice.value.copy(connection = VoiceConnectionState.IDLE)
        delete("owner")
        verify(exactly = 1) { sessions.stop() }
    }

    @Test fun inheritedSettingsReachTheAdvertisedModelAndItsVoiceWhenStartingInline() =
        runTest(mainDispatcherRule.dispatcher) {
            val sessions = mockk<VoiceSessions>(relaxed = true)
            every { sessions.state } returns MutableStateFlow(VoiceSessionState())
            val repository = mockk<VoiceRepository>()
            val realtime = mockk<RealtimeRepository>()
            val first = model("first", "first-voice")
            val preferred = model("preferred", "preferred-voice")
            coEvery { repository.models() } returns listOf(first, preferred)
            coEvery { realtime.providers() } returns
                listOf(RealtimeProvider("openai", true, "preferred", emptyList(), "legacy-voice", emptyList()))
            val state = MutableStateFlow(ChatsUiState(selectedConversationId = "conversation", realtimeProvider = "openai"))
            ChatVoiceCoordinator(sessions, repository = repository, realtimeRepository = realtime).bind(backgroundScope, state)
            runCurrent()

            assertEquals(preferred, state.value.voiceModel())
            assertEquals("", state.value.realtimeModel)
            assertTrue(sessions.startInlineVoice(state.value))
            verify {
                sessions.start(
                    match { it.model == "preferred" && it.voice == "preferred-voice" && it.conversationId == "conversation" },
                )
            }
        }

    @Test fun openAiLiveDefaultsRespectExplicitChoicesAndUnrelatedSettingsUpdates() {
        val realtime = model("gpt-realtime", "marin").copy(isDefault = true)
        val previous = model("gpt-live-1.1", "marin").copy(runtime = "live", protocolVersion = 1, websocketRoute = "/live")
        val latest = previous.copy(id = "openai:gpt-live-1.2", providerModel = "gpt-live-1.2", isDefault = true)
        val state =
            ChatsUiState(
                voiceModels = listOf(realtime, previous, latest),
                voiceDefaultModels = mapOf("openai" to realtime.providerModel),
            )

        val unmarked = latest.copy(isDefault = false)
        val customDefault = previous.copy(isDefault = true)
        assertEquals(latest, state.voiceModel())
        assertEquals(unmarked, state.copy(voiceModels = listOf(realtime, unmarked)).voiceModel())
        assertEquals(customDefault, state.copy(voiceModels = listOf(customDefault, unmarked)).voiceModel())
        assertEquals(realtime, state.copy(voiceModels = listOf(realtime, latest.copy(configured = false))).voiceModel())
        assertEquals(realtime, state.copy(voiceModels = listOf(previous, realtime)).voiceModel())

        val saved = AppSettings(realtimeModel = realtime.providerModel)
        val initial = state.withComposerSettings(saved, true)
        assertEquals(realtime, initial.voiceModel())
        val chosen = ChatActionReducer.reduce(initial, ChatsAction.SelectVoiceModel(previous.id), ChatDraft(null, "")).state
        assertEquals(previous, chosen.withComposerSettings(saved.copy(instructions = "updated"), false).voiceModel())
        assertEquals(previous, chosen.withComposerSettings(saved.copy(realtimeVoice = "other"), false).voiceModel())
        assertEquals("other", initial.withComposerSettings(saved.copy(realtimeVoice = "other"), false).realtimeVoice)
        assertEquals(latest, chosen.withComposerSettings(saved.copy(realtimeModel = ""), false).voiceModel())
    }

    @Test fun explicitModelAndSupportedVoiceOverrideTheProviderDefault() {
        val sessions = mockk<VoiceSessions>(relaxed = true)
        val state =
            ChatsUiState(
                selectedConversationId = "conversation",
                realtimeProvider = "openai",
                realtimeModel = "chosen",
                realtimeVoice = "chosen-voice",
                voiceModels = listOf(model("preferred", "preferred-voice"), model("chosen", "chosen-voice")),
                voiceDefaultModels = mapOf("openai" to "preferred"),
            )
        assertTrue(sessions.startInlineVoice(state))
        verify { sessions.start(match { it.model == "chosen" && it.voice == "chosen-voice" }) }
    }

    @Test fun liveToolHandlingAppliesToTheChosenModelAndResetsWhenSwitching() {
        val sessions = mockk<VoiceSessions>(relaxed = true)
        val muse =
            model("muse-realtime-voice-1.0", "jade").copy(
                provider = "meta",
                id = "meta:muse-realtime-voice-1.0",
                runtime = "live",
                protocolVersion = 1,
                websocketRoute = "/live",
                delegationModes = listOf("client", "responses"),
            )
        val legacy = model("realtime", "marin")
        val initial = ChatsUiState(selectedConversationId = "conversation", voiceModels = listOf(muse, legacy))
        val draft = ChatDraft(null, "")
        val selected = ChatActionReducer.reduce(initial, ChatsAction.SelectVoiceModel(muse.id), draft).state
        val state = ChatActionReducer.reduce(selected, ChatsAction.SelectVoiceDelegation("responses"), draft).state

        assertTrue(sessions.startInlineVoice(state))
        verify { sessions.start(match { it.catalogModelId == muse.id && it.delegationMode == "responses" }) }
        val switched = ChatActionReducer.reduce(state, ChatsAction.SelectVoiceModel(legacy.id), draft).state
        assertEquals(null, switched.voiceDelegationMode)
    }

    @Test fun managedAzureKeepsTheExactProviderWhenTwoCatalogEntriesShareAModelName() {
        val sessions = mockk<VoiceSessions>(relaxed = true)
        val openai = model("gpt-live-1.1", "marin").copy(runtime = "live", protocolVersion = 1, websocketRoute = "/live")
        val azure = openai.copy(id = "azure:gpt-live-1.1", provider = "azure")
        val previous = ChatsUiState(selectedConversationId = "conversation", voiceModels = listOf(openai, azure))
        val state = ChatActionReducer.reduce(previous, ChatsAction.SelectVoiceModel(azure.id), ChatDraft(null, "")).state
        assertTrue(sessions.startInlineVoice(state))
        verify { sessions.start(match { it.provider == "azure" && it.catalogModelId == azure.id && it.runtime == "live" }) }
    }

    @Test fun unavailableDefaultMetadataKeepsTheAvailableCallModels() =
        runTest(mainDispatcherRule.dispatcher) {
            val sessions = mockk<VoiceSessions>(relaxed = true)
            every { sessions.state } returns MutableStateFlow(VoiceSessionState())
            val repository = mockk<VoiceRepository>()
            val realtime = mockk<RealtimeRepository>()
            val available = model("available", "voice")
            coEvery { repository.models() } returns listOf(available)
            coEvery { realtime.providers() } throws IllegalStateException("metadata unavailable")
            val state = MutableStateFlow(ChatsUiState())
            ChatVoiceCoordinator(sessions, repository = repository, realtimeRepository = realtime).bind(backgroundScope, state)
            runCurrent()

            assertEquals(listOf(available), state.value.voiceModels)
            assertEquals(available, state.value.voiceModel())
        }

    private fun model(
        id: String,
        voice: String,
    ) = VoiceModel(
        id = "openai:$id",
        displayName = id,
        provider = "openai",
        providerModel = id,
        voices = listOf(RealtimeVoice(voice, voice, null, null, null)),
        defaultVoice = voice,
        configured = true,
    )
}
