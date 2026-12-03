package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatReviewRegressionTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `recovery preserves a pending policy write instead of restoring the listed policy`() =
        runTest {
            val original =
                ConversationSummary(
                    id = "one",
                    title = "One",
                    model = "model",
                    createdAt = null,
                    lastActivityAt = null,
                    hasUnread = false,
                    latestMessageSequence = null,
                    lastReadMessageSequence = null,
                    instructions = null,
                    assistantId = null,
                    delegationEnabled = true,
                )
            val state =
                MutableStateFlow(
                    ChatsUiState(
                        selectedConversationId = "one",
                        conversations = listOf(original),
                        delegationEnabled = false,
                        delegationSaving = true,
                    ),
                )
            val conversations = mockk<ConversationRepository>()
            val pending = CompletableDeferred<Unit>()
            coEvery { conversations.updateDelegation("one", false) } coAnswers { pending.await() }
            val updater = ChatDelegationUpdater(conversations)
            updater.update(this, state, false)
            runCurrent()
            val snapshot = RunRecovery(Run("run", "one", RunStatus.RUNNING), 1, emptyList(), null)
            val recovered = updater.restore(state.value.withRecoveredRun(snapshot))
            assertEquals(false, recovered.delegationEnabled)
            assertTrue(recovered.delegationSaving)
            pending.complete(Unit)
            runCurrent()
        }

    @Test fun `malformed or missing approval envelopes block approve but retain the exact reject target`() {
        val malformed =
            listOf(
                null,
                Json.parseToJsonElement("null"),
                Json.parseToJsonElement("""{"gatedToolCalls":{"toolName":"gmail_send"}}"""),
                Json.parseToJsonElement("""{"gatedToolCalls":[null]}"""),
                Json.parseToJsonElement("""[{"toolName":"calculator"},null]"""),
                Json.parseToJsonElement("""[{}]"""),
                Json.parseToJsonElement("""[{"toolName":" gmail_send "}]"""),
            )
        malformed.forEach { payload ->
            val state = ChatsUiState(activeRunId = "run", pendingApproval = PendingRunApproval("approval-one", "Review", payload))
            assertNull(state.approvalTarget(approved = true))
            assertEquals("run" to "approval-one", state.approvalTarget(approved = false))
        }
    }

    @Test fun `incomplete identities and redacted previews block submission but preserve rejection`() {
        val valid = (syntheticMailApprovalPayload() as JsonArray).single() as JsonObject
        val invalidCalls =
            listOf(
                JsonObject(valid - "providerCallId"),
                JsonObject(valid + ("providerCallId" to JsonPrimitive(" "))),
                JsonObject(valid - "summary"),
                JsonObject(valid + ("summary" to JsonPrimitive("  "))),
                JsonObject(valid + ("displayArguments" to Json.parseToJsonElement("""{"redactions":["body"]}"""))),
            )
        for (call in invalidCalls) {
            for (payload in listOf(call, JsonArray(listOf(call)), JsonObject(mapOf("gatedToolCalls" to JsonArray(listOf(call)))))) {
                val state = ChatsUiState(activeRunId = "run", pendingApproval = PendingRunApproval("approval-one", "Send", payload))
                assertNull(state.approvalTarget(approved = true))
                assertEquals("run" to "approval-one", state.approvalTarget(approved = false))
            }
        }
        val duplicate =
            ChatsUiState(activeRunId = "run", pendingApproval = PendingRunApproval("approval-one", "Send", JsonArray(listOf(valid, valid))))
        assertNull(duplicate.approvalTarget(approved = true))
        assertEquals("run" to "approval-one", duplicate.approvalTarget(approved = false))
        for (payload in listOf(valid, JsonArray(listOf(valid)), JsonObject(mapOf("gatedToolCalls" to JsonArray(listOf(valid)))))) {
            val state = ChatsUiState(activeRunId = "run", pendingApproval = PendingRunApproval("approval-one", "Send", payload))
            assertEquals("run" to "approval-one", state.approvalTarget(approved = true))
        }
    }

    @Test fun `mail display arguments never replace the frozen preview for approval while rejection stays available`() {
        for (tool in listOf("gmail_send", "outlook_send")) {
            val payload =
                Json.parseToJsonElement(
                    """[{"toolName":"$tool","displayArguments":{"value":{"body":"Shortened display"}}}]""",
                )
            val state = ChatsUiState(activeRunId = "run", pendingApproval = PendingRunApproval("approval-one", "Send", payload))
            assertNull(state.approvalTarget(approved = true))
            assertEquals("run" to "approval-one", state.approvalTarget(approved = false))
        }
    }

    @Test fun `missing or malformed original calendar preview preserves only the exact reject target`() {
        val invalidBefore =
            listOf("", ",\"before\":null", ",\"before\":[]", ",\"before\":\"original\"") +
                listOf("null", "42", "true", "[]", "{}").map { ",\"before\":{\"recurringEventId\":$it}" } +
                listOf("null", "42", "true", "\"RRULE:FREQ=DAILY\"", "{}").map { ",\"before\":{\"recurrence\":$it}" }
        for (provider in listOf("google", "microsoft")) {
            for (before in invalidBefore) {
                val payload =
                    Json.parseToJsonElement(
                        """[{"toolName":"${provider}_calendar_update","requestedPayloadPreview":
                    {"provider":"$provider","operation":"update","providerAccountId":"a","calendarId":"c"$before}}]""",
                    )
                val state = ChatsUiState(activeRunId = "run", pendingApproval = PendingRunApproval("approval-one", "Update", payload))
                assertNull(state.approvalTarget(approved = true))
                assertEquals("run" to "approval-one", state.approvalTarget(approved = false))
            }
        }
    }

    @Test fun `ordinary calendar update can be approved but invalid scope preserves only reject`() {
        for (provider in listOf("google", "microsoft")) {
            val preview = calendarPreview(provider, "update")
            val call =
                JsonObject(
                    mapOf(
                        "toolName" to JsonPrimitive("${provider}_calendar_update"),
                        "providerCallId" to JsonPrimitive("calendar-call"),
                        "summary" to JsonPrimitive("Update event"),
                        "requestedPayloadPreview" to preview,
                    ),
                )
            val valid = JsonArray(listOf(call))
            val state = ChatsUiState(activeRunId = "run", pendingApproval = PendingRunApproval("approval-one", "Update", valid))
            assertEquals("run" to "approval-one", state.approvalTarget(approved = true))
            val scope = if (provider == "google") "occurrence" else "series"
            val scoped = JsonObject(preview + ("occurrenceScope" to JsonPrimitive(scope)))
            val invalid = JsonArray(listOf(JsonObject(call + ("requestedPayloadPreview" to scoped))))
            val blocked = state.copy(pendingApproval = PendingRunApproval("approval-one", "Update", invalid))
            assertNull(blocked.approvalTarget(approved = true))
            assertEquals("run" to "approval-one", blocked.approvalTarget(approved = false))
        }
    }

    @Test fun `every calendar action requires its complete frozen preview for approve in every canonical payload shape`() {
        val cases =
            listOf("google", "microsoft").flatMap { provider ->
                listOf("create", "update", "cancel", "respond").map { provider to it }
            }
        for ((provider, operation) in cases) {
            val preview = calendarPreview(provider, operation)
            val incomplete = preview.keys.map { JsonObject(preview - it) }
            for (value in listOf(preview) + incomplete) {
                val call =
                    JsonObject(
                        mapOf(
                            "toolName" to JsonPrimitive("${provider}_calendar_$operation"),
                            "providerCallId" to JsonPrimitive("calendar-call"),
                            "summary" to JsonPrimitive("Review calendar change"),
                            "requestedPayloadPreview" to value,
                            "displayArguments" to JsonObject(mapOf("value" to preview)),
                        ),
                    )
                val payloads = listOf(call, JsonArray(listOf(call)), JsonObject(mapOf("gatedToolCalls" to JsonArray(listOf(call)))))
                for (payload in payloads) {
                    val pending = PendingRunApproval("approval-one", "Calendar change", payload)
                    val state = ChatsUiState(activeRunId = "run", pendingApproval = pending)
                    assertEquals(if (value == preview) "run" to "approval-one" else null, state.approvalTarget(approved = true))
                    assertEquals("run" to "approval-one", state.approvalTarget(approved = false))
                }
            }
        }
    }

    @Test fun `calendar provider mismatch has no approve target while reject preserves exact request identity`() {
        val payload =
            Json.parseToJsonElement(
                """[{"toolName":"google_calendar_create","requestedPayloadPreview":
            {"provider":"microsoft","operation":"create","providerAccountId":"a","calendarId":"c"}}]""",
            )
        val state =
            ChatsUiState(
                activeRunId = "run",
                pendingApproval = PendingRunApproval("approval-one", "Calendar change", payload),
            )
        assertEquals(null, state.approvalTarget(approved = true))
        assertEquals("run" to "approval-one", state.approvalTarget(approved = false))
    }

    @Test fun `truncated before preview has no approve target while reject remains available`() {
        val payload =
            Json.parseToJsonElement(
                """[{"toolName":"google_calendar_update","requestedPayloadPreview":
            {"provider":"google","operation":"update","providerAccountId":"a","calendarId":"c","occurrenceScope":"series",
            "before":{"truncatedFields":["description"]}}}]""",
            )
        val state = ChatsUiState(activeRunId = "run", pendingApproval = PendingRunApproval("approval-one", "Calendar change", payload))
        assertEquals(null, state.approvalTarget(approved = true))
        assertEquals("run" to "approval-one", state.approvalTarget(approved = false))
    }

    @Test fun `hydrated history deduplicates canonical images before Compose receives keys`() {
        val image = RunContent("image", mediaId = "saved", url = "https://old.test/image", mimeType = "image/png")
        val message =
            ConversationMessage("message", null, "assistant", null, listOf(image, image.copy(url = "https://new.test/image")), null, "chat")
        val rows = ChatsUiState(messages = listOf(message)).timeline()
        assertEquals(
            1,
            rows
                .single()
                .message.content.size,
        )
        assertEquals(
            "https://new.test/image",
            rows
                .single()
                .message.content
                .single()
                .url,
        )
    }

    @Test fun `aggregate photo limit rejects before another large base64 allocation without losing draft`() {
        val attachment = ChatImageAttachment("one", "one.png", "image/png", "a".repeat(12 * 1024 * 1024))
        val state = ChatsUiState(draft = "keep", attachments = listOf(attachment))
        val next =
            ChatActionReducer
                .reduce(
                    state,
                    ChatsAction.AddImage("two.png", "image/png", ByteArray(8 * 1024 * 1024)),
                    ChatDraft(null, "keep"),
                ).state
        assertSame(state.attachments, next.attachments)
        assertEquals("keep", next.draft)
        assertTrue(next.errorMessage.orEmpty().contains("total upload limit"))
    }

    private fun calendarPreview(
        provider: String,
        operation: String,
    ): JsonObject {
        val preview =
            Json.parseToJsonElement(
                """{"provider":"$provider","operation":"$operation","providerAccountId":"a","accountEmail":"owner@example.test",
            "calendarId":"c","calendarName":"Team","digest":"${"a".repeat(64)}","sendUpdates":"all",
            "eventId":"event","expectedVersion":"version","before":{"id":"event","calendarId":"c","version":"version",
            "title":"Original","start":{"dateTime":"2026-11-01T09:00:00-05:00","timeZone":"America/New_York"},
            "end":{"dateTime":"2026-11-01T10:00:00-05:00","timeZone":"America/New_York"},"attendees":[]},
            "changes":{"summary":"Synthetic","start":{"dateTime":"2026-11-01T09:00:00-05:00","timeZone":"America/New_York"},
            "end":{"dateTime":"2026-11-01T10:00:00-05:00","timeZone":"America/New_York"}}}""",
            ) as JsonObject
        return when (operation) {
            "create" -> JsonObject(preview - "eventId" - "expectedVersion" - "before")
            "cancel" -> JsonObject(preview + ("changes" to JsonObject(emptyMap())))
            "respond" -> JsonObject(preview + ("changes" to Json.parseToJsonElement("""{"responseStatus":"accepted"}""")))
            else -> preview
        }
    }
}
