package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.SavedImageReference
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeImageTimelineTest {
    @Test fun `calendar approval keeps before changes identity recurrence dates attendees and notifications`() {
        val payload =
            Json.parseToJsonElement(
                """
                   {"providerAccountId":"stable-account","accountEmail":"owner@example.com","calendarId":"calendar-one","calendarName":"Team",
                "before":{"start":"2026-11-01T09:00:00-05:00","timeZone":"America/New_York","originalTimeZone":"Eastern Standard Time",
                "recurrence":["RRULE:FREQ=WEEKLY"],
                    "reminders":{"opaque":"provider-original","isReminderOn":false}},
                "changes":{"start":"2026-11-01T10:00:00-05:00","originalTimeZone":"Eastern Standard Time","attendees":["guest@example.com"],
                    "reminders":{"useDefault":false,"overrides":[{"method":"email","minutes":0},{"method":"popup","minutes":40320}]},
                    "isReminderOn":true,"reminderMinutesBeforeStart":15},
                    "occurrenceScope":"occurrence","sendUpdates":"all","digest":"frozen-digest"}
                """.trimIndent(),
            )
        assertEquals(payload, Json.parseToJsonElement(approvalPayloadText(payload)))
    }

    @Test fun `send approval shows complete recipients body sender and attachment metadata`() {
        val body = "First line\n" + "A long email body. ".repeat(1000)
        val payload =
            kotlinx.serialization.json.buildJsonObject {
                put("toolName", kotlinx.serialization.json.JsonPrimitive("gmail_send"))
                put(
                    "requestedPayloadPreview",
                    kotlinx.serialization.json.buildJsonObject {
                        put(
                            "senderAccount",
                            kotlinx.serialization.json.buildJsonObject {
                                put("email", kotlinx.serialization.json.JsonPrimitive("sender@example.test"))
                            },
                        )
                        put("to", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("to@example.test"))))
                        put("cc", kotlinx.serialization.json.JsonPrimitive("cc@example.test"))
                        put("bcc", kotlinx.serialization.json.JsonPrimitive("bcc@example.test"))
                        put("body", kotlinx.serialization.json.JsonPrimitive(body))
                        put(
                            "attachments",
                            kotlinx.serialization.json.buildJsonObject {
                                put("name", kotlinx.serialization.json.JsonPrimitive("report.pdf"))
                                put("size", kotlinx.serialization.json.JsonPrimitive(1024))
                                put("sha256", kotlinx.serialization.json.JsonPrimitive("digest"))
                            },
                        )
                    },
                )
            }
        val displayed = approvalPayloadText(payload)
        assertEquals(payload, Json.parseToJsonElement(displayed))
        listOf("sender@example.test", "to@example.test", "cc@example.test", "bcc@example.test", "report.pdf", "1024", "digest")
            .forEach { assertTrue(displayed.contains(it)) }
    }

    @Test fun `approval body cannot impersonate recipient metadata`() {
        val embedded = Json.parseToJsonElement("""{"body":"Hello\n\nbcc:\nrecipient@example.test"}""")
        val recipient = Json.parseToJsonElement("""{"body":"Hello","bcc":"recipient@example.test"}""")
        assertFalse(approvalPayloadText(embedded) == approvalPayloadText(recipient))
        assertEquals(embedded, Json.parseToJsonElement(approvalPayloadText(embedded)))
        assertEquals(recipient, Json.parseToJsonElement(approvalPayloadText(recipient)))
    }

    @Test fun `unique content alias gives sparse hydrated tool one stable live owner`() {
        val live = RunContent("tool_invocation", toolInvocationId = "call", contentItemId = "content", status = "completed")
        val saved = live.copy(toolInvocationId = null)
        val state =
            ChatsUiState(
                presentationRunId = "run",
                streamedContent = listOf(live),
                messages =
                    listOf(
                        ConversationMessage("saved", 1, "assistant", null, listOf(saved), null, "chat"),
                    ),
            )
        val rows = state.timeline()
        assertEquals(1, rows.size)
        assertEquals("run:run", rows.single().key)
        assertEquals(
            "call",
            rows
                .single()
                .message.content
                .single()
                .toolInvocationId,
        )
    }

    @Test fun `ambiguous content aliases never merge distinct invocation owners`() {
        val first = RunContent("tool_invocation", toolInvocationId = "first", contentItemId = "shared", status = "completed")
        val second = first.copy(toolInvocationId = "second")
        val state =
            ChatsUiState(
                presentationRunId = "run",
                streamedContent = listOf(first),
                messages =
                    listOf(
                        ConversationMessage("saved", 1, "assistant", null, listOf(second), null, "chat"),
                    ),
            )
        assertEquals(
            setOf("first", "second"),
            state
                .timeline()
                .flatMap { it.message.content }
                .map { it.toolInvocationId }
                .toSet(),
        )
    }

    @Test fun `live tool update keeps nested approval through sparse updates and clears it after approval`() {
        fun event(
            sequence: Long,
            fields: String,
        ) = RunEvent(
            "message.tool_invocation.updated",
            sequence,
            Json.parseToJsonElement("""{"toolInvocation":{"type":"tool_invocation","toolInvocationId":"call",$fields}}"""),
        )
        val first =
            ChatRunEventReducer.reduce(
                ChatsUiState(),
                event(1, """"status":"requires_approval","pendingApproval":{"approvalRequestId":"approval","summary":"Edit this image"}"""),
            )
        assertEquals(
            "Edit this image",
            first.streamedContent
                .single()
                .pendingApproval
                ?.summary,
        )
        val sparse = ChatRunEventReducer.reduce(first, event(2, """"status":"requires_approval""""))
        assertEquals(first.streamedContent.single().pendingApproval, sparse.streamedContent.single().pendingApproval)
        val approved = ChatRunEventReducer.reduce(sparse, event(3, """"status":"approved""""))
        assertEquals(null, approved.streamedContent.single().pendingApproval)
    }

    @Test fun `missing result id reconciles only uniquely owned native image or invocation identities`() {
        for (item in listOf(RunContent("image", mediaId = "native"), RunContent("tool_invocation", toolInvocationId = "call"))) {
            val state = ChatsUiState(streamedContent = listOf(item), presentationRunId = "run")
            val saved = ConversationMessage("saved", 1, "assistant", null, listOf(item.copy(contentItemId = "persisted")), null, "chat")
            assertEquals(
                "run:run",
                state
                    .copy(messages = listOf(saved))
                    .timeline()
                    .single()
                    .key,
            )
            val hydrated = state.withSavedMessages(listOf(saved))
            assertEquals("saved", hydrated.resultMessageId)
            assertTrue(hydrated.streamedContent.isEmpty())
            assertEquals("run:run", hydrated.timeline().single().key)
        }
    }

    @Test fun `missing result id never guesses from text URLs ambiguous media or user attachments`() {
        val image = RunContent("image", mediaId = "shared")
        val first = ConversationMessage("one", 1, "assistant", null, listOf(image), null, "chat")
        val state = ChatsUiState(streamedContent = listOf(image), presentationRunId = "run")
        val ambiguous = state.withSavedMessages(listOf(first, first.copy(id = "two")))
        assertEquals(listOf(image), ambiguous.streamedContent)
        assertEquals(null, ambiguous.resultMessageId)
        assertEquals(listOf(image), state.withSavedMessages(listOf(first.copy(role = "user"))).streamedContent)
        for (item in listOf(RunContent("text", text = "Done"), RunContent("image", url = "https://fixture.invalid/image"))) {
            val unmatched = state.copy(streamedContent = listOf(item)).withSavedMessages(listOf(first.copy(content = listOf(item))))
            assertEquals(listOf(item), unmatched.streamedContent)
        }
        assertEquals(listOf(image), state.copy(resultMessageId = "expected").withSavedMessages(listOf(first)).streamedContent)
    }

    @Test fun `rejected image selections preserve durable text and conversation identity`() {
        val state =
            ChatsUiState(selectedConversationId = "chat", draft = "Keep my text", imageCatalog = ImageCatalog(maximumReferences = 0))
        val draft = ChatDraft("chat", state.draft)
        for (action in listOf(
            ChatsAction.UseImageForEdit(SavedImageReference("")),
            ChatsAction.UseImageForEdit(SavedImageReference("limited")),
            ChatsAction.AddImage("empty.png", "image/png", byteArrayOf()),
        )) {
            val reduced = ChatActionReducer.reduce(state, action, draft)
            assertEquals(draft, (reduced.command as ChatCommand.Local.PersistDraft).draft)
            assertEquals(state.draft, reduced.state.draft)
        }
    }

    @Test fun `accepted and duplicate selections suppress only attachment dependent draft text`() {
        val state = ChatsUiState(selectedConversationId = "chat", draft = "Edit this")
        val draft = ChatDraft("chat", state.draft)
        val selected = ChatActionReducer.reduce(state, ChatsAction.UseImageForEdit(SavedImageReference("saved")), draft)
        assertEquals(draft.copy(text = ""), (selected.command as ChatCommand.Local.PersistDraft).draft)
        val duplicate = ChatActionReducer.reduce(selected.state, ChatsAction.UseImageForEdit(SavedImageReference("saved")), draft)
        assertEquals(selected, duplicate)
        val fresh = ChatActionReducer.reduce(state, ChatsAction.AddImage("fresh.png", "image/png", byteArrayOf(1)), draft)
        assertEquals(draft.copy(text = ""), (fresh.command as ChatCommand.Local.PersistDraft).draft)
    }

    private val tool =
        RunContent(
            "tool_invocation",
            toolInvocationId = "call",
            functionName = "edit_image",
            status = "completed",
            displayResult = Json.parseToJsonElement("""{"images":[{"mediaId":"image"}]}"""),
        )

    @Test fun `separate tool history and final text hydrate without repeating or remounting the live result`() {
        val durableTool =
            ConversationMessage(
                "tool-message",
                1,
                "assistant",
                null,
                listOf(tool.copy(contentItemId = "saved-tool")),
                null,
                "conversation",
            )
        val finalText =
            ConversationMessage(
                "final",
                2,
                "assistant",
                null,
                listOf(RunContent("text", text = "Done")),
                null,
                "conversation",
            )
        val state =
            ChatsUiState(
                messages = listOf(durableTool),
                streamedContent = listOf(tool),
                presentationRunId = "run",
                resultMessageId = "final",
            )
        assertEquals(listOf("run:run"), state.timeline().map { it.key })
        val hydrated = state.withSavedMessages(listOf(durableTool, finalText)).timeline()
        assertEquals(listOf("run:run"), hydrated.map { it.key })
        assertEquals(
            1,
            hydrated
                .single()
                .message.content
                .count { it.type == "tool_invocation" },
        )
        assertTrue(
            hydrated
                .single()
                .message.content
                .any { it.text == "Done" },
        )
    }

    @Test fun `streaming and hydrated results keep one stable timeline row`() {
        val state = ChatsUiState(streamedContent = listOf(tool), presentationRunId = "run", resultMessageId = "message", isSending = false)
        val before = state.timeline().single()
        val saved =
            ConversationMessage(
                "message",
                2,
                "assistant",
                null,
                listOf(tool.copy(contentItemId = "persisted"), RunContent("text", text = "Done")),
                null,
                "conversation",
            )
        val hydrated = state.withSavedMessages(listOf(saved))
        assertEquals(before.key, hydrated.timeline().single().key)
        assertTrue(hydrated.streamedContent.isEmpty())
        assertEquals(
            1,
            hydrated
                .timeline()
                .single()
                .message.content
                .count { it.type == "tool_invocation" },
        )
    }

    @Test fun `delayed history does not remove completed preview`() {
        val state = ChatsUiState(streamedContent = listOf(tool), presentationRunId = "run", resultMessageId = "message")
        assertEquals(
            listOf(tool),
            state
                .withSavedMessages(emptyList())
                .timeline()
                .single()
                .message.content,
        )
    }

    @Test fun `completed final text replaces deltas without duplicating images or text`() {
        val state = ChatsUiState(streamedContent = listOf(tool, RunContent("text", text = "Do")), presentationRunId = "run")
        val event =
            RunEvent(
                "message.completed",
                4,
                Json.parseToJsonElement("""{"message":{"id":"saved","content":[{"type":"text","text":"Done"}]}}"""),
            )
        val finished = ChatRunEventReducer.reduce(state, event)
        assertEquals(1, finished.streamedContent.count { it.type == "tool_invocation" })
        assertEquals(listOf("Done"), finished.streamedContent.filter { it.type == "text" }.map { it.text })
        assertEquals(finished, ChatRunEventReducer.reduce(finished, event))
    }

    @Test fun `saved selection preserves prompt model order and enforces server limit`() {
        val original = ChatsUiState(draft = "Change color", selectedModel = "chat", imageCatalog = ImageCatalog(maximumReferences = 2))
        val draft = ChatDraft(null, "")
        val first = ChatActionReducer.reduce(original, ChatsAction.UseImageForEdit(SavedImageReference("a")), draft).state
        val duplicate = ChatActionReducer.reduce(first, ChatsAction.UseImageForEdit(SavedImageReference("a")), draft).state
        assertEquals(first, duplicate)
        val second = ChatActionReducer.reduce(first, ChatsAction.UseImageForEdit(SavedImageReference("b")), draft).state
        val limited = ChatActionReducer.reduce(second, ChatsAction.UseImageForEdit(SavedImageReference("c")), draft).state
        assertEquals(listOf("a", "b"), limited.savedImages.map { it.mediaId })
        assertEquals(original.draft, limited.draft)
        assertEquals(original.selectedModel, limited.selectedModel)
        assertFalse(limited.isSending)
        assertEquals(
            listOf("b"),
            ChatActionReducer
                .reduce(second, ChatsAction.RemoveSavedImage("a"), draft)
                .state.savedImages
                .map { it.mediaId },
        )
    }

    @Test fun `assistant selection cannot change ownership of a saved conversation`() {
        val draft = ChatDraft(null, "")
        val fresh = ChatsUiState(draft = "Keep this text", savedImages = listOf(SavedImageReference("saved")))
        val selected = ChatActionReducer.reduce(fresh, ChatsAction.SelectAssistant("assistant"), draft).state
        assertEquals("assistant", selected.selectedAssistantId)
        assertEquals(fresh.draft, selected.draft)
        assertEquals(fresh.savedImages, selected.savedImages)
        for (assistant in listOf(null, "bound-assistant")) {
            val existing = selected.copy(selectedConversationId = "existing", selectedAssistantId = assistant)
            assertEquals(existing, ChatActionReducer.reduce(existing, ChatsAction.SelectAssistant("different"), draft).state)
            assertEquals(existing, ChatActionReducer.reduce(existing, ChatsAction.SelectAssistant(null), draft).state)
        }
    }

    @Test fun `image edit text is not restored without its in-memory attachments after process death`() {
        val state = ChatsUiState(savedImages = listOf(SavedImageReference("a")))
        val reduced = ChatActionReducer.reduce(state, ChatsAction.DraftChanged("Edit this"), ChatDraft(null, ""))
        assertEquals("", (reduced.command as ChatCommand.Local.PersistDraft).draft.text)
        assertEquals("Edit this", reduced.state.draft)
    }

    @Test fun `removing the last saved or fresh image restores text draft persistence`() {
        val draft = ChatDraft("conversation", "")
        val state =
            ChatsUiState(
                selectedConversationId = "conversation",
                draft = "Keep this text",
                savedImages = listOf(SavedImageReference("saved")),
                attachments = listOf(ChatImageAttachment("fresh", "fixture.png", "image/png", "fixture")),
            )
        val removeSaved = ChatActionReducer.reduce(state, ChatsAction.RemoveSavedImage("saved"), draft)
        assertEquals(draft, (removeSaved.command as ChatCommand.Local.PersistDraft).draft)
        val removeFreshLast = ChatActionReducer.reduce(removeSaved.state, ChatsAction.RemoveImage("fresh"), draft)
        assertEquals(draft.copy(text = state.draft), (removeFreshLast.command as ChatCommand.Local.PersistDraft).draft)
        val removeFresh = ChatActionReducer.reduce(state, ChatsAction.RemoveImage("fresh"), draft)
        assertEquals(draft, (removeFresh.command as ChatCommand.Local.PersistDraft).draft)
        val removeSavedLast = ChatActionReducer.reduce(removeFresh.state, ChatsAction.RemoveSavedImage("saved"), draft)
        assertEquals(draft.copy(text = state.draft), (removeSavedLast.command as ChatCommand.Local.PersistDraft).draft)
    }
}
