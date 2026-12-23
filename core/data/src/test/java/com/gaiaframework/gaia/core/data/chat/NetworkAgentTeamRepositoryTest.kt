package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec
import com.gaiaframework.gaia.core.network.AgentTeamsClient
import com.gaiaframework.gaia.core.network.dto.TeamPresetDto
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkAgentTeamRepositoryTest {
    private val client = mockk<AgentTeamsClient>()
    private val teams = NetworkAgentTeamRepository(client)
    private val role = AgentTeamRole("qa", "Analyst", subagentId = "old", bindingRevision = 6, fallbackModels = listOf("g/a", "o/b"))
    private val task = AgentTeamTaskSpec("check", "qa", "Run checks", "Verify", emptyList(), readResources = listOf("config"))
    private val preset = AgentTeamPreset("p", "Tests", listOf(role), 4L, tasks = listOf(task), projectId = "proj", shareKnowledge = true)

    @Test
    fun updateKeepsOwnerChoicesWithoutWorkerBindings() =
        runBlocking {
            val sent = slot<TeamPresetDto>()
            coEvery { client.updatePreset("p", "key", capture(sent)) } returns preset
            teams.save(preset, "key")
            val request = sent.captured
            assertEquals(4L, request.expectedRevision)
            assertTrue(request.shareKnowledge)
            assertEquals("proj", request.projectId)
            assertEquals(listOf("g/a", "o/b"), request.roles.single().fallbackModels)
            assertNull(request.roles.single().subagentId)
            assertEquals(1L, request.roles.single().bindingRevision)
            assertEquals(listOf("config"), request.tasks.single().readResources)
        }

    @Test
    fun creationCannotEnableKnowledgeOutsideAProject() =
        runBlocking {
            val sent = slot<TeamPresetDto>()
            coEvery { client.createPreset("key", capture(sent)) } returns preset
            teams.save(preset.copy(id = "", projectId = null), "key")
            assertFalse(sent.captured.shareKnowledge)
            assertNull(sent.captured.expectedRevision)
        }
}
