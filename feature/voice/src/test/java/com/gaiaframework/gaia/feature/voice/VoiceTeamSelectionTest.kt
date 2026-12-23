package com.gaiaframework.gaia.feature.voice

import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.realtime.VoiceSessionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceTeamSelectionTest {
    private val shared = AgentTeamPreset("public", "Review", emptyList(), 1)
    private val scoped = shared.copy(id = "private", projectId = "project")
    private val live =
        VoiceModel(
            "live",
            "Live",
            "openai",
            "voice",
            runtime = "live",
            protocolVersion = 1,
            websocketRoute = "/live",
            delegatedWork = true,
        )
    private val state =
        VoiceUiState(
            models = listOf(live),
            selectedProvider = live.provider,
            selectedModel = live.providerModel,
            teamCatalog = AgentTeamCatalog(enabled = true, presets = listOf(shared, scoped)),
        )

    @Test
    fun newCallRejectsProjectSelectionAndStalePreset() {
        assertEquals(state, state.chooseTeam(VoiceAction.SelectTeam(true, scoped.id)))
        val selected = state.chooseTeam(VoiceAction.SelectTeam(true, shared.id))
        assertEquals(shared.id, selected.teamPresetId)
        assertNull(selected.startError(VoiceSessionMode.Call))
        val removed = selected.copy(teamCatalog = AgentTeamCatalog(enabled = true))
        assertNotNull(removed.startError(VoiceSessionMode.Call))
        assertNull(removed.chooseTeam(VoiceAction.SelectTeam(false)).startError(VoiceSessionMode.Call))
        assertNull(removed.chooseTeam(VoiceAction.SelectTeam(true)).startError(VoiceSessionMode.Call))
    }
}
