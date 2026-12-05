package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatDraft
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
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRunStarterTest {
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
                assertEquals(emptyList<String>(), request.captured.tools)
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
            assertTrue(draft.copy(imageCatalog = ImageCatalog()).videoIssue != null)
            val incompatible = draft.copy(selectedModel = "text-model")
            assertTrue(incompatible.videoIssue != null)
            assertTrue(runCatching { starter.start(incompatible) }.isFailure)
            val restored = incompatible.copy(selectedModel = conv.model)
            assertEquals(null, restored.videoIssue)
            val request = slot<NewRun>()
            coEvery { drafts.clear() } returns Unit
            coEvery { runs.create(capture(request)) } returns Run("run", conv.id, RunStatus.QUEUED)
            starter.start(restored)
            assertEquals(listOf("video", "image"), request.captured.content.map { it.type })
            assertEquals(listOf("data:video/mp4;base64,AAAA", "data:image/jpeg;base64,/9j/2Q=="), request.captured.content.map { it.url })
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
