package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.RealtimeVoice
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class VoiceTeamCapabilityTest {
    private val teams = mockk<AgentTeamRepository>()
    private val voices = mockk<VoiceRepository>()
    private val chats = mockk<ConversationRepository>()
    private val context = VoiceCallContext(voices, chats, mockk(), teams)
    private val call =
        VoiceSessionConfiguration(
            "provider",
            VoiceSessionMode.Call,
            "chat",
            catalogModelId = "live",
            supportsSubagents = true,
        )
    private val model =
        VoiceModel(
            "live",
            "Live",
            "provider",
            "voice",
            "live",
            1,
            "/live",
            listOf(RealtimeVoice("voice", "Voice", null, null, null)),
            "voice",
            configured = true,
            delegatedWork = true,
        )

    init {
        coEvery { voices.models() } returns listOf(model)
        coEvery { chats.conversation("chat") } returns
            ConversationSummary("chat", "Chat", "model", null, null, false, null, null, null, "assistant")
    }

    @Test
    fun anInheritedTeamCanUseTheInspectorWithoutChangingChatSettings() =
        runTest {
            coEvery { teams.catalog() } returns AgentTeamCatalog(true)
            assertTrue(context.prepare(call).agentTeams)
            coVerify(exactly = 0) { chats.create(any()) }
        }

    @Test
    fun newStandardCallSkipsTeamDiscovery() =
        runTest {
            val settings = mockk<SettingsRepository>()
            every { settings.settings } returns flowOf(AppSettings())
            coEvery { chats.create(any()) } returns ConversationSummary("new", "Chat", "model", null, null, false, null, null, null, null)
            val created = VoiceCallContext(voices, chats, settings, teams).prepare(call.copy(conversationId = null))
            assertFalse(created.agentTeams)
            coVerify(exactly = 0) { teams.catalog() }
        }

    @Test
    fun unavailableDeploymentsDoNotAdvertiseCapabilitiesToOlderServers() =
        runTest {
            coEvery { teams.catalog() } returns AgentTeamCatalog(false) andThenThrows IOException()
            assertFalse(context.prepare(call).agentTeams)
            assertFalse(context.prepare(call).agentTeams)
        }

    @Test
    fun modelsAndClientsWithoutDelegatedWorkSkipTeamProbe() =
        runTest {
            assertFalse(context.prepare(call.copy(supportsSubagents = false)).agentTeams)
            coEvery { voices.models() } returns listOf(model.copy(delegatedWork = false))
            assertFalse(context.prepare(call).agentTeams)
            coVerify(exactly = 0) { teams.catalog() }
        }
}
