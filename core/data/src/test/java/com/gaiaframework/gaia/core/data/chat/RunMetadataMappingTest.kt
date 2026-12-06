package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.dto.RunDto
import com.gaiaframework.gaia.core.network.dto.RunListDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RunMetadataMappingTest {
    @Test fun `run DTO and message ownership survive mapping without persisting contents`() =
        runBlocking {
            val dto =
                RunDto(
                    "run",
                    "chat",
                    "completed",
                    resultMessageId = "result",
                    createdAt = "2026-10-21T10:00:00Z",
                    completedAt = "2026-10-21T10:02:00Z",
                    statusDetail = "waiting_for_approval",
                    origin = "watcher",
                    watcherId = "watcher",
                    watcherCheckId = "check",
                )
            val api = mockk<GaiaApi>()
            coEvery { api.run("run") } returns dto
            coEvery { api.runs("chat", limit = 200) } returns
                RunListDto(listOf(dto, dto.copy(id = "foreign", conversationId = "other")))
            val repository = NetworkRunRepository(api, mockk(), mockk(), mockk())
            val run = repository.run("run")
            assertEquals(RunStatus.COMPLETED, run.status)
            assertEquals(dto.createdAt, run.createdAt)
            assertEquals(dto.completedAt, run.completedAt)
            assertEquals(dto.statusDetail, run.statusDetail)
            assertEquals(dto.origin, run.origin)
            assertEquals(dto.watcherId, run.watcherId)
            assertEquals(dto.watcherCheckId, run.watcherCheckId)
            assertEquals(listOf(run), repository.conversationRuns("chat"))
            val messages =
                ConversationJsonMapper.messages(
                    Json.parseToJsonElement(
                        """[{"id":"part","role":"assistant","content":"Progress","runId":"run"},
                           {"id":"result","role":"assistant","content":"Result"}]""",
                    ),
                )
            assertEquals("run", messages.first().runId)
            assertNull(messages.last().runId)
            assertEquals(listOf("Progress", "Result"), messages.map { it.content.single().text })
        }
}
