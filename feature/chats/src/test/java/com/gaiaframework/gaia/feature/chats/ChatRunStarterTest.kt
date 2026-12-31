package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatDefaults
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ChatInputLimits
import com.gaiaframework.gaia.core.model.CodeChatTools
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.model.ToolFunction
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRunStarterTest {
    @Test
    fun existingChatSendsOnlyOptedInAndAdvertisedTaskTools() =
        runTest {
            val chat = conversation()
            val request = slot<NewRun>()
            coEvery { runs.create(capture(request)) } returns Run("run", chat.id, RunStatus.QUEUED)
            var policy = "confirm"
            val api =
                CodeClient { path, _ ->
                    val caps = """{"enabled":true,"version":1,"chatTasks":true,"chatTaskPolicy":"$policy","canCreate":false}"""
                    CodeReply(200, if (path == "code/capabilities") caps else """{"sessions":[]}""")
                }
            val code = ChatCodeController(api, this)
            val catalog =
                ImageCatalog(
                    chatModels = listOf(CatalogModel(chat.model, "GAIA", "llm", supportsTools = true)),
                    codeChatFunctions = CodeChatTools.all,
                )
            val state =
                ChatsUiState(
                    selectedConversationId = chat.id,
                    conversations = listOf(chat),
                    draft = "Check this task",
                    imageCatalog = catalog,
                    selectedModel = chat.model,
                    selectedToolFunctions = CodeChatTools.all.toList(),
                )
            val submission = ChatSubmission(MutableStateFlow(state), dependencies, starter, code)

            suspend fun sent(snapshot: ChatsUiState = state): Set<String> {
                submission.start(snapshot) { true }
                return request.captured.tools
                    .orEmpty()
                    .toSet()
            }

            val reads = setOf("list_code_targets", "list_code_tasks", "get_code_task_status", "get_code_task_results")
            code.refresh(chat.id, null)
            assertTrue(sent().isEmpty())
            code.actions(true)
            assertEquals(reads + "stop_code_task" + "continue_code_task", sent())
            policy = "automatic"
            code.refresh(chat.id, null)
            assertTrue(sent().isEmpty())
            code.actions(true)
            assertEquals(reads + "stop_code_task_automatic" + "continue_code_task_automatic", sent())
            assertEquals(reads, sent(state.copy(imageCatalog = catalog.copy(codeChatFunctions = reads))))
            assertTrue(sent(state.copy(conversations = listOf(chat.copy(projectId = "project")))).isEmpty())
            assertTrue(sent(state.copy(conversations = listOf(chat.copy(assistantId = "assistant")))).isEmpty())
            code.actions(false)
            assertTrue(sent().isEmpty())
        }

    @Test
    fun firstPersonalMessageCarriesOptedInToolsAndPreservesThemOnAdmission() = firstMessage("confirm", CodeChatTools.confirm)

    @Test
    fun firstPersonalMessageCanSelectAutomaticTools() = firstMessage("automatic", CodeChatTools.automatic)

    private fun firstMessage(
        policy: String,
        expected: Set<String>,
    ) = runTest {
        val chat = conversation()
        val request = slot<NewRun>()
        coEvery { conversations.create(any()) } returns chat
        coEvery { runs.create(capture(request)) } returns Run("run", chat.id, RunStatus.QUEUED)
        val api =
            CodeClient { path, _ ->
                assertEquals("code/capabilities", path)
                CodeReply(200, """{"enabled":true,"version":1,"chatTasks":true,"chatTaskPolicy":"$policy","canCreate":true}""")
            }
        val code = ChatCodeController(api, this)
        code.refresh(null, null)
        code.actions(true)
        val catalog =
            ImageCatalog(
                chatModels = listOf(CatalogModel(chat.model, "GAIA", "llm", supportsTools = true)),
                codeChatFunctions = expected,
            )
        val initial = ChatsUiState(draft = "Fix the calendar", imageCatalog = catalog, selectedModel = chat.model, fresh = true)
        val submission = ChatSubmission(MutableStateFlow(initial), dependencies, starter, code)
        submission.start(initial) { true }
        assertEquals(
            expected,
            request.captured.tools
                .orEmpty()
                .toSet(),
        )
        assertEquals(chat.id, code.state.value.origin)
        val existing = initial.copy(selectedConversationId = chat.id, conversations = listOf(chat))
        assertEquals(expected, code.configure(existing).selectedToolFunctions.toSet())
    }

    @Test
    fun `only the disclosed Desk starter requests a regular chat over a Fresh default`() =
        runTest {
            val creation = slot<NewConversation>()
            coEvery { conversations.create(capture(creation)) } returns conversation()
            coEvery { runs.create(any()) } returns Run("run", conversation().id, RunStatus.QUEUED)
            val state = ChatsUiState(chatDefaults = ChatDefaults(fresh = true, workUpdatesSupported = false))
            val draft = ChatDraft(null, "Earlier work")
            val prompt = "Help me with my email"
            val desk = ChatLaunchParser.parse("chat/new", deskPrompt = prompt)
            starter.start(ChatActionReducer.newChat(state, draft, desk))
            assertEquals(false, creation.captured.fresh)
            val link = ChatLaunchParser.parse("chat/new?prompt=Help%20me%20with%20my%20email&fresh=false&deskPrompt=mail")
            assertEquals(prompt, link.prompt)
            starter.start(ChatActionReducer.newChat(state, draft, link))
            assertEquals(null, creation.captured.fresh)
        }

    @Test fun `new conversation sends the saved supported effort to the actual run request`() =
        runTest {
            val created = conversation().copy(model = "reasoner")
            val creation = slot<NewConversation>()
            coEvery { conversations.create(capture(creation)) } returns created
            val request = slot<NewRun>()
            coEvery { runs.create(capture(request)) } returns Run("run", created.id, RunStatus.QUEUED)
            val catalog =
                ImageCatalog(chatModels = listOf(CatalogModel("reasoner", "Reasoner", "llm", supportedReasoningEfforts = listOf("high"))))
            val initial =
                ChatsUiState(
                    imageCatalog = catalog,
                    composerDefaults =
                        AppSettings(
                            model = "reasoner",
                            reasoningEffortsByModel =
                                mapOf(
                                    "reasoner" to "high",
                                ),
                        ),
                )
            val fresh =
                ChatActionReducer.newChat(
                    initial,
                    com.gaiaframework.gaia.core.model
                        .ChatDraft(null, "Hello"),
                )
            starter.start(fresh)
            assertEquals("reasoner", request.captured.model)
            assertEquals(JsonPrimitive("high"), request.captured.settings?.get("reasoningEffort"))
            assertEquals(JsonPrimitive("high"), creation.captured.settings?.get("reasoningEffort"))
        }

    private val conversations = mockk<ConversationRepository>()
    private val runs = mockk<RunRepository>()
    private val drafts = mockk<ChatDraftStore>()
    private val dependencies =
        ChatDependencies(
            conversations = conversations,
            runs = runs,
            drafts = drafts,
            assistants = mockk<AssistantRepository>(),
            settings = mockk<SettingsRepository>(),
            speech = mockk<SpeechRepository>(),
        )
    private val starter = ChatRunStarter(dependencies)

    @Test
    fun `saved streaming choice reaches new and existing conversation runs`() =
        runTest {
            val current = conversation()
            coEvery { conversations.create(any()) } returns current
            coEvery { conversations.conversation(current.id) } returns current
            val requests = mutableListOf<NewRun>()
            coEvery { runs.create(capture(requests)) } returns Run("run", current.id, RunStatus.QUEUED)
            for (selected in listOf(null, current.id)) {
                for (streaming in listOf(true, false)) {
                    starter.start(
                        ChatsUiState(
                            selectedConversationId = selected,
                            draft = "Hello",
                            composerDefaults = AppSettings(providerStreamingEnabled = streaming),
                        ),
                    )
                }
            }
            assertEquals(listOf(true, false, true, false), requests.map { it.providerStreamingEnabled })
        }

    @Test
    fun `new Conversations preserve explicit delegation overrides and omitted Assistant inheritance`() =
        runTest {
            val requests = mutableListOf<NewConversation>()
            coEvery { conversations.create(capture(requests)) } returns conversation()
            coEvery { runs.create(any()) } returns Run("run", "conversation-1", RunStatus.QUEUED)
            for (enabled in listOf(null, false, true)) {
                starter.start(ChatsUiState(draft = "Task", selectedAssistantId = "assistant", delegationEnabled = enabled))
            }
            assertEquals(listOf(null, false, true), requests.map { it.delegationEnabled })
        }

    @Test
    fun `failed run creation does not clear a normal recoverable draft`() =
        runTest {
            val conversation = conversation()
            coEvery { runs.create(any()) } throws IllegalStateException("offline")
            val result =
                runCatching {
                    starter.start(
                        ChatsUiState(
                            conversations = listOf(conversation),
                            selectedConversationId = conversation.id,
                            draft = "keep me",
                        ),
                    )
                }
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            coVerify(exactly = 1) { runs.create(any()) }
            coVerify(exactly = 0) { drafts.clear() }
            coVerify(exactly = 0) { drafts.clearIfMatches(any()) }
        }

    @Test
    fun `library draft sends saved IDs without clearing the regular draft`() =
        runTest {
            val request = slot<NewRun>()
            val conversation = conversation()
            coEvery { runs.create(capture(request)) } returns Run("run-1", conversation.id, RunStatus.QUEUED)
            starter.start(
                ChatsUiState(
                    conversations = listOf(conversation),
                    selectedConversationId = conversation.id,
                    isolatedDraft = true,
                    savedImages = listOf(SavedImageReference("saved", "https://expired.example/image")),
                ),
            )
            coVerify(exactly = 0) { drafts.clear() }
            assertEquals(
                "saved",
                request.captured.content
                    .single()
                    .mediaId,
            )
            assertEquals(
                null,
                request.captured.content
                    .single()
                    .url,
            )
        }

    @Test
    fun `Fresh and unknown chats preserve explicit selections after filtering the last tool`() =
        runTest {
            val chat = conversation()
            val request = slot<NewRun>()
            coEvery { runs.create(capture(request)) } returns Run("run", chat.id, RunStatus.QUEUED)
            val work = "get_briefing"
            val lookup = "web_search"
            val state =
                ChatsUiState(
                    selectedConversationId = chat.id,
                    selectedModel = chat.model,
                    draft = "Hello",
                    imageCatalog =
                        ImageCatalog(
                            chatModels = listOf(CatalogModel(chat.model, "Chat", "llm", supportsTools = true)),
                            tools = listOf(ToolFunction(work, "Briefing", "work"), ToolFunction(lookup, "Search", "web")),
                        ),
                )

            suspend fun tools(
                fresh: Boolean?,
                selected: List<String>,
            ): List<String>? {
                starter.start(state.copy(conversations = listOf(chat.copy(fresh = fresh)), selectedToolFunctions = selected))
                return request.captured.tools
            }

            assertEquals(null, tools(true, emptyList()))
            assertEquals(emptyList<String>(), tools(true, listOf(work)))
            assertEquals(emptyList<String>(), tools(null, listOf(work)))
            assertEquals(listOf(lookup), tools(true, listOf(work, lookup)))
            assertEquals(listOf(work), tools(false, listOf(work)))
        }

    @Test
    fun `all native image models omit editing tools from actual Run requests`() =
        runTest {
            val nativeModels = listOf("google/gemini-3.1-flash-lite-image", "google/gemini-3.1-flash-image", "google/gemini-3-pro-image")
            coEvery { drafts.clear() } returns Unit
            nativeModels.forEach { model ->
                val request = slot<NewRun>()
                val conversation = conversation().copy(model = model)
                coEvery { runs.create(capture(request)) } returns Run("run-1", conversation.id, RunStatus.QUEUED)
                starter.start(
                    ChatsUiState(
                        conversations = listOf(conversation),
                        selectedConversationId = conversation.id,
                        selectedModel = model,
                        savedImages = listOf(SavedImageReference("saved")),
                        selectedToolFunctions = listOf("edit_image"),
                        imageCatalog =
                            ImageCatalog(
                                editingEnabled = true,
                                chatModels = listOf(CatalogModel(model, model, "llm", true, true)),
                                tools = listOf(ToolFunction("edit_image", "Edit", "imageEditing")),
                            ),
                    ),
                )
                assertEquals(null, request.captured.tools)
                assertEquals(model, request.captured.model)
            }
        }

    @Test
    fun `camera jpeg retains its media type in the run content`() =
        runTest {
            val request = slot<NewRun>()
            val conversation = conversation()
            coEvery { drafts.clear() } returns Unit
            coEvery { runs.create(capture(request)) } returns Run("run-1", conversation.id, RunStatus.QUEUED)

            starter.start(
                ChatsUiState(
                    conversations = listOf(conversation),
                    selectedConversationId = conversation.id,
                    selectedModel = conversation.model,
                    attachments =
                        listOf(
                            ChatImageAttachment(
                                id = "image-1",
                                displayName = "camera.jpg",
                                mimeType = "image/jpeg",
                                base64 = "/9j/2Q==",
                            ),
                        ),
                ),
            )

            assertEquals(
                "data:image/jpeg;base64,/9j/2Q==",
                request.captured.content
                    .single()
                    .url,
            )
        }

    @Test
    fun `MP4 survives model switches and serializes alongside images only on a video model`() =
        runTest {
            val conv = conversation().copy(model = "video-model")
            val catalog =
                ImageCatalog(
                    chatModels =
                        listOf(
                            CatalogModel("video-model", "Video", "llm", inputModalities = listOf("text", "image", "video")),
                            CatalogModel("text-model", "Text", "llm", inputModalities = listOf("text")),
                        ),
                )
            val attachments =
                listOf(
                    ChatImageAttachment("clip", "sample.mp4", "video/mp4", "AAAA"),
                    ChatImageAttachment("photo", "sample.jpg", "image/jpeg", "/9j/2Q=="),
                )
            val draft =
                ChatsUiState(
                    conversations = listOf(conv),
                    selectedConversationId = conv.id,
                    selectedModel = conv.model,
                    attachments = attachments,
                    imageCatalog = catalog,
                )
            assertTrue(draft.copy(imageCatalog = ImageCatalog()).mediaIssue != null)
            val incompatible = draft.copy(selectedModel = "text-model")
            assertTrue(incompatible.mediaIssue != null)
            val rejection = runCatching { starter.start(incompatible) }.exceptionOrNull()
            assertTrue(rejection is IllegalArgumentException && rejection.message?.contains("video") == true)
            val restored = incompatible.copy(selectedModel = conv.model)
            assertEquals(null, restored.mediaIssue)
            val request = slot<NewRun>()
            coEvery { drafts.clear() } returns Unit
            coEvery { runs.create(capture(request)) } returns Run("run", conv.id, RunStatus.QUEUED)
            starter.start(restored)
            assertEquals(listOf("video", "image"), request.captured.content.map { it.type })
            assertEquals(listOf("data:video/mp4;base64,AAAA", "data:image/jpeg;base64,/9j/2Q=="), request.captured.content.map { it.url })
        }

    @Test
    fun `audio requires the selected model and preserves content order across a switch`() =
        runTest {
            val conv = conversation().copy(model = "both")
            coEvery { conversations.conversation(conv.id) } returns conv
            val draft =
                ChatsUiState(
                    selectedConversationId = conv.id,
                    conversations = listOf(conv),
                    selectedModel = conv.model,
                    imageCatalog =
                        ImageCatalog(
                            chatModels =
                                listOf(
                                    CatalogModel("both", "Both", "llm", inputModalities = listOf("audio", "video")),
                                    CatalogModel("video", "Video only", "llm", inputModalities = listOf("video")),
                                ),
                        ),
                    attachments =
                        listOf(
                            ChatImageAttachment("1", "Recording.m4a", "audio/mp4", "AQID"),
                            ChatImageAttachment("2", "Clip.mp4", "video/mp4", "BAUG"),
                        ),
                )
            val incompatible = reduceModelSelection(draft, "video").state
            assertEquals(draft.attachments, incompatible.attachments)
            assertTrue(incompatible.mediaIssue?.contains("audio") == true)
            val rejection = runCatching { starter.start(incompatible) }.exceptionOrNull()
            assertTrue(rejection is IllegalArgumentException && rejection.message?.contains("audio") == true)
            assertTrue(draft.copy(imageCatalog = ImageCatalog()).mediaIssue != null)
            assertTrue(draft.copy(attachments = draft.attachments + draft.attachments + draft.attachments).mediaIssue != null)
            val request = slot<NewRun>()
            coEvery { drafts.clear() } returns Unit
            coEvery { runs.create(capture(request)) } returns Run("run", conv.id, RunStatus.QUEUED)
            starter.start(reduceModelSelection(incompatible, "both").state)
            assertEquals(listOf("audio", "video"), request.captured.content.map { it.type })
            assertEquals(listOf("data:audio/mp4;base64,AQID", "data:video/mp4;base64,BAUG"), request.captured.content.map { it.url })
        }

    @Test
    fun `six clips reach the run in order after switching to a limited model and back`() =
        runTest {
            val conv = conversation().copy(model = "roomy")
            coEvery { conversations.conversation(conv.id) } returns conv
            val catalog =
                listOf("roomy" to 6, "limited" to 3).map { (id, cap) ->
                    CatalogModel(
                        id,
                        id,
                        "llm",
                        inputModalities = listOf("video"),
                        inputLimits = ChatInputLimits(maxAttachments = 12, maxVideos = cap),
                    )
                }
            val draft =
                ChatsUiState(
                    selectedConversationId = conv.id,
                    conversations = listOf(conv),
                    selectedModel = conv.model,
                    imageCatalog = ImageCatalog(chatModels = catalog),
                )
            val clips = List(6) { ChatsAction.AddImage("$it.mp4", "video/mp4", byteArrayOf(it.toByte())) }
            val full = ChatActionReducer.reduce(draft, ChatsAction.AddFiles(clips), ChatDraft(null, "")).state
            assertEquals(6, full.attachments.size)
            assertEquals(0, full.remainingAttachments("video"))
            val limited = reduceModelSelection(full, "limited").state
            assertEquals(full.attachments, limited.attachments)
            assertTrue(limited.mediaIssue.orEmpty().contains("3 videos"))
            assertTrue(runCatching { starter.start(limited) }.exceptionOrNull() is IllegalArgumentException)
            coVerify(exactly = 0) { runs.create(any()) }
            val request = slot<NewRun>()
            coEvery { runs.create(capture(request)) } returns Run("run", conv.id, RunStatus.QUEUED)
            starter.start(reduceModelSelection(limited, "roomy").state)
            assertEquals("roomy", request.captured.model)
            assertEquals(List(6) { "video" }, request.captured.content.map { it.type })
            assertEquals(full.attachments.map { "data:video/mp4;base64,${it.base64}" }, request.captured.content.map { it.url })
        }

    @Test
    fun `combined audio and video respect the encoded byte boundary`() {
        val room = MAX_CHAT_MEDIA_ENCODED - mediaUrlSize("audio/mp4", 0) - mediaUrlSize("video/mp4", 4)
        val audio = ChatImageAttachment("one", "voice.m4a", "audio/mp4", "A".repeat(room.toInt()))
        val video = ChatImageAttachment("two", "clip.mp4", "video/mp4", "AAAA")
        val state =
            ChatsUiState(
                selectedModel = "both",
                imageCatalog =
                    ImageCatalog(
                        chatModels = listOf(CatalogModel("both", "Both", "llm", inputModalities = listOf("audio", "video"))),
                    ),
                attachments = listOf(audio, video),
            )
        assertEquals(null, state.mediaIssue)
        assertTrue(state.copy(attachments = listOf(audio, video.copy(base64 = "AAAAAAAA"))).mediaIssue != null)
    }

    @Test
    fun `attachment-only chats use the selected media kinds without a private filename`() =
        runTest {
            val created = conversation()
            val requests = mutableListOf<NewConversation>()
            coEvery { conversations.create(capture(requests)) } returns created
            coEvery { runs.create(any()) } returns Run("run", created.id, RunStatus.QUEUED)
            val model = CatalogModel(created.model, "Media", "llm", inputModalities = listOf("image", "audio", "video"))
            val state = ChatsUiState(selectedModel = model.id, imageCatalog = ImageCatalog(chatModels = listOf(model)))
            val audio = ChatImageAttachment("a", "private.wav", "audio/wav", "", mediaId = "audio")
            val video = ChatImageAttachment("v", "private.mp4", "video/mp4", "", mediaId = "video")
            val image = ChatImageAttachment("i", "private.jpg", "image/jpeg", "AQID")

            for (attachments in listOf(listOf(audio), listOf(video), listOf(image), listOf(audio, video))) {
                starter.start(state.copy(attachments = attachments))
            }

            assertEquals(
                listOf("Audio conversation", "Video conversation", "Image conversation", "Media conversation"),
                requests.map { it.title },
            )
        }

    @Test
    fun `typing during a long upload keeps the next draft without resending the clip`() =
        runTest {
            val created = conversation()
            coEvery { runs.create(any()) } returns Run("run", created.id, RunStatus.QUEUED)
            val model = CatalogModel(created.model, "Media", "llm", inputModalities = listOf("audio"))
            val snapshot =
                ChatsUiState(
                    conversations = listOf(created),
                    selectedConversationId = created.id,
                    selectedModel = model.id,
                    imageCatalog = ImageCatalog(chatModels = listOf(model)),
                    attachments = listOf(ChatImageAttachment("a", "sample.wav", "audio/wav", "", mediaId = "saved")),
                    draft = "  Review this  ",
                )
            val started = starter.start(snapshot)
            assertEquals("", optimisticRunState(snapshot, started, snapshot.draft).draft)
            val next = optimisticRunState(snapshot.copy(draft = "A follow-up"), started, snapshot.draft)
            assertEquals("A follow-up", next.draft)
            assertTrue(next.attachments.isEmpty())
            val sent = next.messages.single()
            assertEquals("Review this", sent.content.first().text)
        }

    private fun conversation() =
        ConversationSummary(
            id = "conversation-1",
            title = "Camera chat",
            model = "openai/gpt-5.4",
            createdAt = null,
            lastActivityAt = null,
            hasUnread = false,
            latestMessageSequence = null,
            lastReadMessageSequence = null,
            instructions = null,
            assistantId = null,
        )
}
