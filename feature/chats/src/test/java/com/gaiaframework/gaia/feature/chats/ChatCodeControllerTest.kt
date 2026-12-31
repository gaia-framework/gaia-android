package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.gaia.core.model.CodeChatTools
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.RunContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatCodeControllerTest {
    private val id = "a".repeat(64)
    private val caps =
        """{"enabled":true,"version":1,"canCreate":true,"chatDelegation":true,"chatTasks":true,
        "targets":[{"id":"calendar","name":"Calendar","branch":"main","host":"Managed Docker"}]}"""
    private val task =
        """{"id":"task-1","title":"Fix","repository":"Calendar","targetId":"calendar","origin":"one","branch":"main",
        "host":"Managed Docker","state":"review","version":2,"model":"test","updatedAt":"today"}"""
    private val conversation = ConversationSummary("one", "Chat", "model", null, null, false, null, null, null, null)
    private val result =
        RunContent(
            "tool_invocation",
            functionName = DRAFT_TOOL,
            status = "completed",
            toolId = "gaiaCodeDelegation",
            displayResult =
                Json.parseToJsonElement(
                    """{"value":{"id":"$id","task":"Fix","status":"draft","targetId":"untrusted"}}""",
                ),
        )

    private fun chat(content: RunContent = result): ChatsUiState =
        ChatsUiState(
            selectedConversationId = conversation.id,
            conversations = listOf(conversation),
            messages = listOf(ConversationMessage("m", null, "assistant", null, listOf(content), null, "one")),
        )

    @Test
    fun onlyStructuredLatestPersonalDraftIsOffered() {
        val state = chat()
        assertEquals(CodeDraft(id, "Fix"), state.codeDraft())
        assertEquals(CodeDraft(id, "Fix"), state.copy(messages = emptyList(), streamedContent = listOf(result)).codeDraft())
        assertNull(chat(result.copy(toolId = "other")).codeDraft())
        assertNull(chat(result.copy(type = "text")).codeDraft())
        assertNull(chat(result.copy(status = "running")).codeDraft())
        assertNull(chat(result.copy(displayResult = Json.parseToJsonElement("""{"value":"bad"}"""))).codeDraft())
        assertNull(state.copy(messages = state.messages + state.messages.single().copy(role = "user")).codeDraft())
        assertNull(state.copy(isSending = true).codeDraft())
        assertNull(state.copy(selectedProjectId = "project").codeDraft())
        assertNull(state.copy(conversations = listOf(conversation.copy(projectId = "project"))).codeDraft())
        assertNull(state.copy(selectedAssistantId = "assistant").codeDraft())
        assertNull(state.copy(conversations = emptyList()).codeDraft())
        assertNull(state.copy(messages = listOf(state.messages.single().copy(conversationId = "another"))).codeDraft())
    }

    @Test
    fun firstMessageOptInSpeedsUpDispatchUntilCompletionAndClearsForNewChat() =
        runTest {
            val api = CodeClient { path, _ -> CodeReply(200, if (path == "code/capabilities") caps else """{"sessions":[]}""") }
            val code = ChatCodeController(api, this)
            code.refresh(null, null)
            assertEquals(15000L, code.state.value.pollInterval(true))
            code.actions(true)
            assertEquals(CodeChatTools.confirm, code.configure(ChatsUiState()).selectedToolFunctions.toSet())
            code.admitted(conversation)
            assertTrue(code.state.value.managing)
            assertEquals(2500L, code.state.value.pollInterval(true))
            assertEquals(15000L, code.state.value.pollInterval(false))
            code.refresh(null, null)
            assertFalse(code.state.value.managing)
            assertEquals(15000L, code.state.value.pollInterval(true))
        }

    @Test
    fun toolsRequireSeparateOptInAndOnlyApplyToThisPersonalChat() =
        runTest {
            val api = CodeClient { path, _ -> CodeReply(200, if (path == "code/capabilities") caps else """{"sessions":[]}""") }
            val code = ChatCodeController(api, this)
            val original = chat().copy(selectedToolFunctions = listOf("unrelated"))
            code.refresh("one", null)
            code.suggestions(true)
            assertEquals(listOf("unrelated", DRAFT_TOOL), code.configure(original).selectedToolFunctions)
            code.actions(true)
            assertEquals(CodeChatTools.confirm + DRAFT_TOOL + "unrelated", code.configure(original).selectedToolFunctions.toSet())
            assertEquals(listOf("unrelated"), code.configure(original.copy(selectedProjectId = "private")).selectedToolFunctions)
            code.refresh("two", null)
            assertEquals(original.selectedToolFunctions, code.configure(original).selectedToolFunctions)
            val old =
                code.state.value.access!!
                    .copy(chatTasks = false)
            assertTrue(ChatCodeState(access = old, actions = CodeChatTools.confirm).tools(codeTools.toList()).isEmpty())
        }

    @Test
    fun policyChangesRequireANewOptInAndRejectStaleClicks() =
        runTest {
            var policy = "confirm"
            val api =
                CodeClient { _, _ ->
                    CodeReply(200, caps.replace("\"targets\"", "\"chatTaskPolicy\":\"$policy\",\"targets\""))
                }
            val code = ChatCodeController(api, this)
            val original = ChatsUiState(selectedToolFunctions = codeTools.toList())

            fun selected() = code.configure(original).selectedToolFunctions.toSet()
            code.refresh(null, null)
            assertTrue(selected().isEmpty())
            code.actions(true)
            assertEquals(CodeChatTools.confirm, selected())
            policy = "automatic"
            code.refresh(null, null)
            assertTrue(selected().isEmpty())
            code.actions(true, CodeChatTools.confirm)
            assertTrue(selected().isEmpty())
            code.actions(true)
            val automatic = selected()
            val mutations = setOf("start_code_task", "continue_code_task", "stop_code_task")
            assertEquals(CodeChatTools.confirm - mutations + mutations.map { "${it}_automatic" }, automatic)
            val state = code.state.value
            val limited = state.copy(access = state.access!!.copy(canCreate = false))
            assertEquals(automatic - "start_code_task_automatic", limited.tools(emptyList()).toSet())
            assertTrue(code.configure(original.copy(selectedProjectId = "private")).selectedToolFunctions.isEmpty())
            policy = "confirm"
            code.refresh(null, null)
            assertTrue(selected().isEmpty())
            code.actions(true)
            assertEquals(CodeChatTools.confirm, selected())
            code.actions(false)
            assertTrue(selected().isEmpty())
            assertEquals("Continue coding task", CodeChatTools.label("continue_code_task_automatic"))
        }

    @Test
    fun startingRequiresAnExplicitTargetAndSuppressesDuplicateDraftOnReopen() =
        runTest {
            var seen = false
            val response = task.dropLast(1) + ""","draftId":"$id"}"""
            val api =
                CodeClient { path, _ ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, caps)
                        "code/sessions?origin=one" -> CodeReply(200, """{"sessions":[${if (seen) response else ""}]}""")
                        "code/sessions" -> {
                            check(!seen)
                            seen = true
                            CodeReply(202, task)
                        }
                        else -> error("wrong route")
                    }
                }
            val code = ChatCodeController(api, this)
            code.refresh("one", chat().codeDraft())
            code.open()
            val form = code.state.value.form!!
            assertEquals("", form.target)
            assertFalse(code.state.value.canStart)
            code.edit(form.copy(target = "calendar"))
            code.start()
            code.start()
            testScheduler.advanceUntilIdle()
            assertTrue(seen)
            assertEquals(
                "task-1",
                code.state.value.current
                    ?.id,
            )
            val restored = ChatCodeController(api, this)
            restored.refresh("one", chat().codeDraft())
            assertNull(restored.state.value.draft)
            assertEquals(
                "review",
                restored.state.value.current
                    ?.state,
            )
        }

    @Test
    fun manualRetryReusesRequestIdAndLateResponsesCannotAppearInAnotherChat() =
        runTest {
            val attempts = mutableListOf<String>()
            val delayed = CompletableDeferred<Unit>()
            val api =
                CodeClient { path, body ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, caps)
                        "code/sessions" -> {
                            attempts += requireNotNull(body)
                            if (attempts.size == 1) throw java.io.IOException()
                            delayed.await()
                            CodeReply(202, task)
                        }
                        else -> CodeReply(200, """{"sessions":[]}""")
                    }
                }
            val code = ChatCodeController(api, this)
            code.refresh("one", null)
            code.open()
            code.edit(ChatCodeForm(prompt = "Fix", target = "calendar"))
            code.start()
            testScheduler.advanceUntilIdle()
            assertTrue(code.state.value.error != null)
            code.start()
            testScheduler.advanceUntilIdle()
            assertEquals(attempts.first(), attempts[1])
            code.refresh("two", null)
            delayed.complete(Unit)
            testScheduler.advanceUntilIdle()
            assertEquals("two", code.state.value.origin)
            assertNull(code.state.value.current)
            assertNull(code.state.value.form)
        }
}
