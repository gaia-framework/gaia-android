package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.voice.VoiceSubagentActivity
import com.gaiaframework.gaia.core.network.SubagentApi
import com.gaiaframework.gaia.core.network.dto.SubagentDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentProjectionTest {
    @Test fun `assignment request identity and timing survive the actual history adapter`() =
        runTest {
            val dto =
                Json.decodeFromString<com.gaiaframework.gaia.core.network.dto.RunDto>(
                    """{"id":"run","conversationId":"child","status":"completed","triggerMessageId":"request",
                    "resultMessageId":"answer","parentRunId":"parent","subagentId":"worker","statusDetail":"waiting_for_approval",
                    "createdAt":"2026-10-24T20:00:00Z","completedAt":"2026-10-24T20:00:06Z"}""",
                )
            val api = mockk<SubagentApi>()
            coEvery { api.runs("worker", null) } returns
                com.gaiaframework.gaia.core.network.dto
                    .SubagentRunListDto(listOf(dto))
            val result =
                NetworkSubagentRepository(
                    api,
                    SubagentOperationStore(MutableStateFlow("fixture")),
                ).runs("worker", null).items.single()
            assertEquals("request", result.triggerMessageId)
            assertEquals("2026-10-24T20:00:00Z", result.createdAt)
            assertEquals("2026-10-24T20:00:06Z", result.completedAt)
            assertEquals("waiting_for_approval", result.statusDetail)
        }

    @Test
    fun `canonical running approval details survive network mapping and terminal state wins`() =
        runTest {
            val wire = """{"id":"child","parentRunId":"parent","rootRunId":"parent","conversationId":"private",
            "name":"Database reviewer","state":"open","revision":2,"currentRunId":"turn","latestRunId":"turn","currentRunStatus":"running",
            "currentRunStatusDetail":"waiting_for_approval","latestRunStatus":"running",
            "latestRunStatusDetail":"waiting_for_approval","assignment":"Complete original assignment"}"""
            val dto = Json.decodeFromString<SubagentDto>(wire)
            val api = mockk<SubagentApi>()
            coEvery { api.get("child") } returns dto
            val worker = NetworkSubagentRepository(api, SubagentOperationStore(MutableStateFlow("fixture"))).get("child")
            assertEquals("Complete original assignment", worker.assignment)
            assertEquals("Database reviewer", worker.name)
            assertEquals("waiting_for_approval", worker.latestRunStatusDetail)
            assertTrue(VoiceSubagentActivity(listOf(worker)).needsAttention)
            assertFalse(VoiceSubagentActivity(listOf(worker.copy(currentRunStatus = "completed"))).needsAttention)
            assertFalse(VoiceSubagentActivity(listOf(worker.copy(state = "closed"))).needsAttention)
            assertFalse(VoiceSubagentActivity(listOf(worker.copy(currentRunId = null))).needsAttention)
            val oldWire = """{"id":"child","parentRunId":"parent","rootRunId":"parent","conversationId":"private",
            "state":"open","revision":1}"""
            assertEquals(null, Json.decodeFromString<SubagentDto>(oldWire).currentRunStatusDetail)
            assertEquals(null, Json.decodeFromString<SubagentDto>(oldWire).name)
        }
}
