package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.dto.RunRecoveryDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebSourcesMappingTest {
    private val sources = """{"version":1,"entries":[{"sourceRef":"capture","toolInvocationId":"tool",
        "url":"https://example.com/page","title":"Observed","faviconUrl":"https://example.com/site.png","observedKind":"extracted_page",
        "observedAt":"2026-10-20T12:00:00Z","citedInAnswer":true}]}"""

    @Test
    fun `history preserves sources for chat and voice task results without inventing ordinary links`() {
        val messages =
            ConversationJsonMapper.messages(
                Json.parseToJsonElement(
                    """[
            {"id":"answer","role":"assistant","conversationId":"conversation","content":"Answer","webSources":$sources,
            "voice":{"sessionId":"session","kind":"task_result","taskId":"task"}},
            {"id":"ordinary","role":"assistant","content":"[link](https://example.com/page)"}]
            """,
                ),
            )

        assertEquals(
            "capture",
            messages[0]
                .webSources
                ?.entries
                ?.single()
                ?.sourceRef,
        )
        assertEquals("task_result", messages[0].voice?.kind)
        assertEquals(
            "https://example.com/site.png",
            messages[0]
                .webSources
                ?.entries
                ?.single()
                ?.faviconUrl,
        )
        assertNull(messages[1].webSources)
    }

    @Test
    fun `recovery wire metadata maps to the same in-memory source contract`() =
        runBlocking {
            val api = mockk<GaiaApi>()
            val dto =
                Json.decodeFromString<RunRecoveryDto>(
                    """{"runId":"run","conversationId":"conversation",
            "status":"running","latestSequence":4,"partialMessage":{"contentItems":[],"webSources":$sources}}""",
                )
            coEvery { api.runRecovery("run") } returns dto
            val repository = NetworkRunRepository(api, mockk(), mockk(), mockk())
            val recovery = repository.recovery("run")

            assertEquals(
                "https://example.com/site.png",
                recovery.webSources
                    ?.entries
                    ?.single()
                    ?.faviconUrl,
            )

            assertEquals(
                "https://example.com/page",
                recovery
                    .webSources
                    ?.entries
                    ?.single()
                    ?.url,
            )
        }
}
