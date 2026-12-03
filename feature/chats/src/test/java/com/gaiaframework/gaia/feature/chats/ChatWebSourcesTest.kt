package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.MessageWebSources
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ChatWebSourcesTest {
    private val raw = """{"version":1,"entries":[{"sourceRef":"source","toolInvocationId":"invocation",
        "url":"https://example.com/","faviconUrl":"https://example.com/site.png","observedKind":"search_result",
        "observedAt":"2026-10-20T00:00:00Z","citedInAnswer":true}]}"""
    private val sources = MessageWebSources.fromJson(Json.parseToJsonElement(raw))
    private val payload =
        Json.parseToJsonElement(
            """{"message":{"id":"message","content":[{"type":"text","text":"Answer"}],"webSources":$raw}}""",
        )

    @Test
    fun `explicit empty completion clears sources after history hydration`() {
        val completed = ChatRunEventReducer.reduce(ChatsUiState(presentationRunId = "run"), RunEvent("run.completed", 1, payload))
        val saved = ConversationMessage("message", 2, "assistant", null, listOf(RunContent("text", text = "Answer")), null, "conversation")
        val hydrated = completed.withSavedMessages(listOf(saved))
        val emptyUpdate = Json.parseToJsonElement("""{"message":{"id":"message","webSources":{"version":1,"entries":[]}}}""")
        val cleared = ChatRunEventReducer.reduce(hydrated, RunEvent("run.completed", 2, emptyUpdate))

        assertEquals(
            MessageWebSources(1, emptyList()),
            cleared
                .timeline()
                .single()
                .message.webSources,
        )
        assertEquals(
            saved.content,
            cleared
                .timeline()
                .single()
                .message.content,
        )
    }

    @Test
    fun `starting another run before first history hydration retains sources only for the prior answer`() {
        val completed =
            ChatRunEventReducer.reduce(
                ChatsUiState(selectedConversationId = "conversation", presentationRunId = "run-a"),
                RunEvent("run.completed", 1, payload),
            )
        val conversation = ConversationSummary("conversation", "Chat", "model", null, null, false, null, null, null, null)
        val sending =
            optimisticRunState(completed, ChatRunStart(conversation, listOf(RunContent("text", text = "Next")), "run-b", "user-b"))
        val sparse = ConversationMessage("message", 2, "assistant", null, listOf(RunContent("text", text = "Answer")), null, "conversation")
        val refreshed = sending.withSavedMessages(listOf(sparse))

        assertEquals(sources, refreshed.messages.single().webSources)
        assertNull(sending.streamedWebSources)
        assertNull(sending.resultMessageId)

        val resultB = Json.parseToJsonElement("""{"message":{"id":"second","content":[{"type":"text","text":"B"}]}}""")
        val completedB = ChatRunEventReducer.reduce(refreshed, RunEvent("run.completed", 1, resultB))
        val second = sparse.copy(id = "second", content = listOf(RunContent("text", text = "B")))
        val settled = completedB.copy(isSending = false).withSavedMessages(listOf(sparse, second))

        assertEquals(sources, settled.messages.first().webSources)
        assertNull(settled.messages.last().webSources)
    }

    @Test
    fun `sparse history retains prior results while sending and after a second run`() {
        val completed = ChatRunEventReducer.reduce(ChatsUiState(presentationRunId = "run-a"), RunEvent("run.completed", 1, payload))
        val sparse = ConversationMessage("message", 2, "assistant", null, listOf(RunContent("text", text = "Answer")), null, "conversation")
        val first = completed.withSavedMessages(listOf(sparse))
        val sending = first.copy(presentationRunId = "run-b", activeRunId = "run-b", resultMessageId = null, isSending = true)
        val duringRefresh = sending.withSavedMessages(listOf(sparse))

        assertEquals(sources, duringRefresh.messages.single().webSources)

        val completedB =
            ChatRunEventReducer.reduce(
                duringRefresh,
                RunEvent(
                    "run.completed",
                    2,
                    Json.parseToJsonElement("""{"message":{"id":"second","content":[{"type":"text","text":"B"}]}}"""),
                ),
            )
        val second = sparse.copy(id = "second", content = listOf(RunContent("text", text = "B")))
        val refreshed = completedB.withSavedMessages(listOf(sparse, second))

        assertEquals(sources, refreshed.messages.first().webSources)
        assertNull(refreshed.messages.last().webSources)

        val explicitEmpty = MessageWebSources(1, emptyList())
        val cleared = refreshed.withSavedMessages(listOf(sparse.copy(webSources = explicitEmpty), second))

        assertEquals(explicitEmpty, cleared.messages.first().webSources)

        val foreign = refreshed.copy(isSending = true).withSavedMessages(listOf(sparse.copy(conversationId = "other"), second))

        assertNull(foreign.messages.first().webSources)
    }

    @Test
    fun `history arriving before completion does not duplicate answer text when the next run starts`() {
        val completed =
            ChatRunEventReducer.reduce(
                ChatsUiState(selectedConversationId = "conversation", presentationRunId = "run-a", isSending = true),
                RunEvent("message.completed", 1, payload),
            )
        val tool = RunContent("tool_invocation", toolInvocationId = "lookup", status = "completed")
        val saved = ConversationMessage("message", 2, "assistant", null, listOf(RunContent("text", text = "Answer")), null, "conversation")
        val hydrated = completed.copy(streamedContent = completed.streamedContent + tool).withSavedMessages(listOf(saved))
        val conversation = ConversationSummary("conversation", "Chat", "model", null, null, false, null, null, null, null)
        val sending = optimisticRunState(hydrated.copy(isSending = false), ChatRunStart(conversation, emptyList(), "run-b", "user-b"))
        val prior = sending.messages.first { it.id == "message" }

        assertEquals(saved.content, prior.content.filter { it.type == "text" })
        assertEquals(listOf(tool), prior.content.filter { it.type == "tool_invocation" })
        assertEquals(sources, prior.webSources)
    }

    @Test
    fun `canonical completion identity wins over conflicting legacy result identity`() {
        val conflicting =
            Json.parseToJsonElement(
                """{"resultMessageId":"legacy","message":{"id":"message","content":[],"webSources":$raw}}""",
            )
        val completed = ChatRunEventReducer.reduce(ChatsUiState(isSending = true), RunEvent("run.completed", 1, conflicting))

        assertEquals("message", completed.resultMessageId)
        assertEquals(sources, completed.streamedWebSources)
        assertFalse(completed.isSending)
        assertNull(completed.activeRunId)
    }

    @Test
    fun `cancelled result identity change clears earlier sources and retains partial content`() {
        assertTerminalIdentityChange("run.cancelled")
    }

    @Test
    fun `failed result identity change clears earlier sources and retains partial content`() {
        assertTerminalIdentityChange("run.failed")
    }

    @Test
    fun `error result identity change clears earlier sources and retains partial content`() {
        assertTerminalIdentityChange("error")
    }

    private fun assertTerminalIdentityChange(name: String) {
        val content = listOf(RunContent("text", text = "Partial answer"))
        val state =
            ChatsUiState(
                resultMessageId = "previous",
                streamedWebSources = sources,
                streamedContent = content,
                activeRunId = "run",
                isSending = true,
            )
        val terminal = Json.parseToJsonElement("""{"resultMessageId":"replacement","errorMessage":"Original failure"}""")
        val completed = ChatRunEventReducer.reduce(state, RunEvent(name, 2, terminal))

        assertEquals("replacement", completed.resultMessageId)
        assertNull(completed.streamedWebSources)
        assertEquals(content, completed.streamedContent)
        assertFalse(completed.isSending)
        assertNull(completed.activeRunId)
        if (name != "run.cancelled") assertEquals("Original failure", completed.errorMessage)
    }

    @Test
    fun `same run recovery clears sources when the canonical answer changes`() {
        val state = ChatsUiState(presentationRunId = "run", resultMessageId = "first", streamedWebSources = sources)
        val recovered = state.withRecoveredRun(RunRecovery(Run("run", "conversation", RunStatus.COMPLETED, "second"), 2, emptyList(), null))

        assertEquals("second", recovered.resultMessageId)
        assertNull(recovered.streamedWebSources)

        val saved = ConversationMessage("second", 2, "assistant", null, emptyList(), null, "conversation")

        assertNull(
            recovered
                .copy(isSending = false)
                .withSavedMessages(listOf(saved))
                .messages
                .single()
                .webSources,
        )
    }

    @Test
    fun `repeated sparse history retains sources only on the same saved message`() {
        val completed = ChatRunEventReducer.reduce(ChatsUiState(presentationRunId = "run"), RunEvent("run.completed", 1, payload))
        val sparse = ConversationMessage("message", 2, "assistant", null, listOf(RunContent("text", text = "Answer")), null, "conversation")
        val first = completed.withSavedMessages(listOf(sparse))

        assertEquals(sources, first.messages.single().webSources)
        assertNull(first.streamedWebSources)

        val repeated = first.withSavedMessages(listOf(sparse))

        assertEquals(sources, repeated.messages.single().webSources)

        val changed = repeated.copy(resultMessageId = "replacement").withSavedMessages(listOf(sparse.copy(id = "replacement")))

        assertNull(changed.messages.single().webSources)
    }

    @Test
    fun `sparse updates retain sources only for the same canonical message identity`() {
        val first = ChatRunEventReducer.reduce(ChatsUiState(), RunEvent("message.completed", 1, payload))
        val same = Json.parseToJsonElement("""{"message":{"id":"message","content":[{"type":"text","text":"Same answer"}]}}""")
        val retained = ChatRunEventReducer.reduce(first, RunEvent("message.completed", 2, same))

        assertEquals(sources, retained.streamedWebSources)

        val replacement = Json.parseToJsonElement("""{"message":{"id":"replacement","content":[{"type":"text","text":"New answer"}]}}""")
        val replaced = ChatRunEventReducer.reduce(retained, RunEvent("message.completed", 3, replacement))

        assertEquals("replacement", replaced.resultMessageId)
        assertNull(replaced.streamedWebSources)
        assertNull(
            replaced
                .timeline()
                .single()
                .message.webSources,
        )

        val sparseCompletion = Json.parseToJsonElement("""{"resultMessageId":"replacement"}""")
        val sparseReplaced = ChatRunEventReducer.reduce(retained, RunEvent("run.completed", 3, sparseCompletion))

        assertEquals("replacement", sparseReplaced.resultMessageId)
        assertNull(sparseReplaced.streamedWebSources)
    }

    @Test
    fun `source-only completion and recovery retain a row and canonical identity before history hydration`() {
        val sourceOnly = Json.parseToJsonElement("""{"message":{"id":"source-only","content":[],"webSources":$raw}}""")
        val complete = ChatRunEventReducer.reduce(ChatsUiState(presentationRunId = "run"), RunEvent("run.completed", 1, sourceOnly))

        assertEquals("source-only", complete.resultMessageId)
        assertEquals(
            sources,
            complete
                .timeline()
                .single()
                .message.webSources,
        )

        val recovered =
            ChatsUiState().withRecoveredRun(
                RunRecovery(Run("run", "conversation", RunStatus.COMPLETED, "source-only"), 1, emptyList(), null, webSources = sources),
            )

        assertEquals(
            sources,
            recovered
                .timeline()
                .single()
                .message.webSources,
        )

        val saved = ConversationMessage("source-only", 2, "assistant", null, emptyList(), null, "conversation", webSources = sources)
        val hydrated = complete.withSavedMessages(listOf(saved))

        assertEquals(
            "source-only",
            hydrated
                .timeline()
                .single()
                .message.id,
        )
        assertEquals(
            sources,
            hydrated
                .timeline()
                .single()
                .message.webSources,
        )
        assertNull(hydrated.streamedWebSources)
    }

    @Test
    fun `message and run completion preserve exact sources through duplicates and saved hydration`() {
        val state = ChatsUiState(activeRunId = "run", presentationRunId = "run", selectedConversationId = "conversation", isSending = true)
        val message = ChatRunEventReducer.reduce(state, RunEvent("message.completed", 4, payload))
        val completed = ChatRunEventReducer.reduce(message, RunEvent("run.completed", 5, payload))

        assertEquals(sources, completed.streamedWebSources)
        assertEquals("message", completed.resultMessageId)
        assertEquals(
            "https://example.com/site.png",
            completed.streamedWebSources
                ?.entries
                ?.single()
                ?.faviconUrl,
        )
        assertFalse(completed.isSending)
        assertEquals(completed, ChatRunEventReducer.reduce(completed, RunEvent("message.completed", 4, payload)))
        assertEquals(
            sources,
            completed
                .timeline()
                .single()
                .message.webSources,
        )

        val saved =
            ConversationMessage(
                "message",
                2,
                "assistant",
                null,
                listOf(RunContent("text", text = "Answer")),
                null,
                "conversation",
                webSources = sources,
            )
        val hydrated = completed.withSavedMessages(listOf(saved))

        assertEquals(
            sources,
            hydrated
                .timeline()
                .single()
                .message.webSources,
        )
        assertNull(hydrated.streamedWebSources)
    }

    @Test
    fun `run completion alone and recovery carry sources even with tool details disabled`() {
        val complete = ChatRunEventReducer.reduce(ChatsUiState(showToolInvocations = false), RunEvent("run.completed", 1, payload))

        assertEquals(
            sources,
            complete
                .timeline()
                .single()
                .message.webSources,
        )
        val recovered =
            ChatsUiState().withRecoveredRun(
                RunRecovery(
                    Run("run", "conversation", RunStatus.RUNNING),
                    4,
                    listOf(RunContent("text", text = "Answer")),
                    null,
                    webSources = sources,
                ),
            )

        assertEquals(
            sources,
            recovered
                .timeline()
                .single()
                .message.webSources,
        )
    }
}
