package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ChatInputLimits
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VideoUnderstandingCapabilities
import com.gaiaframework.gaia.core.model.VideoUnderstandingRequest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ChatVideoReviewTest {
    private val options = VideoUnderstandingCapabilities(listOf("client", "server"), "client", listOf("auto", "full", "range"), 3600)
    private val large = 512L * 1024 * 1024
    private val capable =
        CatalogModel(
            "one",
            "One",
            "llm",
            inputModalities = listOf("video"),
            inputLimits = ChatInputLimits(maxAttachments = 8, maxInlineBytes = 40, maxVideoUploadBytes = large),
            videoUnderstanding = options,
        )
    private val legacy = capable.copy(id = "legacy", inputLimits = null, videoUnderstanding = null)
    private val clientOnly =
        capable.copy(
            id = "other",
            videoUnderstanding = options.copy(allowedExecutionModes = listOf("client"), reviewModes = listOf("auto")),
        )
    private val initial =
        ChatsUiState(
            draft = "Inspect this",
            selectedModel = capable.id,
            imageCatalog = ImageCatalog(chatModels = listOf(capable, clientOnly, legacy)),
        )

    private fun source(size: Long? = large) = ChatUploadSource("test.mp4", size) { error("No eager reads") }

    private fun ChatsUiState.dispatch(action: ChatsAction): ChatsUiState = ChatActionReducer.reduce(this, action, ChatDraft(null, "")).state

    @Test fun uploadsBypassInlineBudgetAndApplyThePerFileLimitBeforeReading() {
        val draft = initial.dispatch(ChatsAction.AddUploads(List(6) { source() }))
        assertEquals(6, draft.pendingUploadCount)
        assertNull(draft.mediaIssue)
        assertTrue(draft.attachments.all { it.base64.isEmpty() })
        val overflow = draft.dispatch(ChatsAction.AddUploads(listOf(source(), source(large + 1))))
        assertEquals(draft.attachments, overflow.attachments)
        assertTrue(overflow.errorMessage.orEmpty().contains("512 MiB"))
        assertEquals(6, draft.addUploads(listOf(source(0))).attachments.size)
        assertEquals(7, draft.addUploads(listOf(source(null))).attachments.size)
        assertNotNull(draft.copy(selectedModel = "legacy").mediaIssue)
        assertEquals(6, draft.copy(selectedModel = "legacy").pendingUploadCount)
    }

    @Test fun pinsTheDisplayedExecutionForSupportedModelsOnly() {
        val draft = initial.addUploads(listOf(source()))
        val automatic = VideoUnderstandingRequest("client", "auto")
        assertEquals(automatic, draft.videoRequest())
        assertNull(draft.copy(selectedModel = legacy.id).videoRequest())
        val hosted = draft.dispatch(ChatsAction.ConfigureVideo("server"))
        assertEquals(VideoUnderstandingRequest("server", "auto"), hosted.videoRequest())
        val other = hosted.dispatch(ChatsAction.SelectModel(clientOnly.id))
        assertEquals(automatic, other.videoRequest())
        assertEquals(automatic, other.dispatch(ChatsAction.ConfigureVideo("server")).videoRequest())
        val back = other.dispatch(ChatsAction.SelectModel(capable.id))
        assertEquals("server", back.videoRequest()?.execution)
        assertEquals(automatic, back.dispatch(ChatsAction.ConfigureVideo("client")).videoRequest())
        val removed = back.removeAttachment(back.attachments.single().id)
        assertNull(initial.videoRequest())
        assertEquals(VideoUnderstandingRequest("server", "auto"), removed.videoRequest())
        val video = RunContent("video", mediaId = "gaia")
        val history = ConversationMessage("id", null, "user", null, listOf(video), null, "chat")
        val followUp = removed.copy(messages = listOf(history))
        assertEquals("server", followUp.videoRequest()?.execution)
        assertEquals(automatic, followUp.copy(selectedModel = clientOnly.id).videoRequest())
        assertNull(followUp.copy(selectedModel = legacy.id).videoRequest())
    }

    @Test fun clientPreferenceOverridesHostedDefaultWhenTheVideoHasScrolledOutOfHistory() =
        runTest {
            val hosted = capable.copy(videoUnderstanding = options.copy(defaultExecutionMode = "server"))
            val chat = ConversationSummary("chat", "Test", hosted.id, null, null, false, null, null, null, null)
            val state =
                initial.copy(
                    imageCatalog = ImageCatalog(chatModels = listOf(hosted, legacy)),
                    selectedConversationId = chat.id,
                    conversations = listOf(chat),
                )
            assertNull(state.videoRequest())
            val local = state.dispatch(ChatsAction.ConfigureVideo("client"))
            val runs = mockk<RunRepository>()
            val request = slot<NewRun>()
            coEvery { runs.create(capture(request)) } returns Run("run", chat.id, RunStatus.QUEUED)
            ChatRunStarter(ChatDependencies(mockk(), runs, mockk(), mockk(), mockk(), mockk())).start(local)
            assertEquals(VideoUnderstandingRequest("client", "auto"), request.captured.videoUnderstanding)
            assertEquals(listOf(RunContent("text", text = "Inspect this")), request.captured.content)

            val serverOnly = options.copy(allowedExecutionModes = listOf("server"), defaultExecutionMode = "server")
            val removed = hosted.copy(videoUnderstanding = serverOnly)
            assertNull(local.copy(imageCatalog = ImageCatalog(chatModels = listOf(removed))).videoRequest())
            assertNull(local.copy(selectedModel = legacy.id).videoRequest())
        }

    @Test fun validatesDecimalRangesAndNeverAppliesFullReviewToSeveralVideos() {
        val draft = initial.addUploads(listOf(source()))
        val range = MediaReviewDraft("range", "0,25", "2.75")
        val reviewed = draft.configureVideo(ChatsAction.ConfigureVideo("client", range))
        assertEquals(VideoUnderstandingRequest("client", "range", 0.25, 2.75), reviewed.videoRequest())
        listOf("", "-1", "NaN", "Infinity", "1e3", "2.75", "3").forEach {
            assertNotNull(reviewed.copy(videoReview = range.copy(start = it)).mediaIssue)
        }
        assertNotNull(range.copy(end = "86400.01").rangeIssue())
        assertNotNull(reviewed.copy(selectedModel = clientOnly.id).mediaIssue)
        val full = reviewed.copy(videoReview = range.copy(mode = "full"))
        assertEquals(VideoUnderstandingRequest("client", "full"), full.videoRequest())
        assertEquals(1, full.addUploads(listOf(source())).draftVideoCount)
        assertEquals("auto", full.removeAttachment(full.attachments.single().id).videoReview.mode)
    }

    @Test fun aPartialUploadFailureKeepsTheDraftAndRetryReusesConfirmedReceipts() =
        runTest {
            val first = source()
            val second = source()
            val runs = mockk<RunRepository>()
            coEvery { runs.uploadVideo(first, large) } returns "saved-one"
            coEvery { runs.uploadVideo(second, large) } throws IOException("offline") andThen "saved-two"
            var draft = initial.addUploads(listOf(first, second))
            val failed = runCatching { draft.uploadMedia(runs) { draft = draft.withSavedUpload(it) } }
            assertTrue(failed.exceptionOrNull() is IOException)
            assertEquals("Inspect this", draft.draft)
            assertEquals(1, draft.pendingUploadCount)
            assertEquals("saved-one", draft.attachments.first().mediaId)
            val ready = draft.uploadMedia(runs) {}
            assertEquals(listOf("saved-one", "saved-two"), ready.attachments.map { it.mediaId })
            assertEquals(0, ready.pendingUploadCount)
            coVerify(exactly = 1) { runs.uploadVideo(first, large) }
        }

    @Test fun stopWhileUploadingKeepsPendingAttachmentsAndNeverStartsARun() =
        runTest {
            val runs = mockk<RunRepository>()
            coEvery { runs.uploadVideo(any(), any()) } coAnswers { awaitCancellation() }
            val dependencies = ChatDependencies(mockk(), runs, mockk(), mockk(), mockk(), mockk())
            val draft = initial.addUploads(listOf(source()))
            val state = MutableStateFlow(draft.copy(isSending = true))
            val submission = ChatSubmission(state, dependencies, ChatRunStarter(dependencies))
            val started = async(start = CoroutineStart.UNDISPATCHED) { submission.start(draft) { true } }
            assertTrue(submission.cancelUpload())
            started.join()
            assertTrue(started.isCancelled)
            assertEquals(draft.attachments, state.value.attachments)
            coVerify(exactly = 0) { runs.create(any()) }
        }

    @Test fun starterOnlySendsConfirmedIdsWithTheRequestedReview() =
        runTest {
            val runs = mockk<RunRepository>()
            val starter = ChatRunStarter(ChatDependencies(mockk(), runs, mockk(), mockk(), mockk(), mockk()))
            val conversation = ConversationSummary("chat", "Test", "one", null, null, false, null, null, null, null)
            val draft = initial.copy(selectedConversationId = "chat", conversations = listOf(conversation)).addUploads(listOf(source()))
            val staged = draft.dispatch(ChatsAction.ConfigureVideo("server", MediaReviewDraft("full")))
            val request = slot<NewRun>()
            coEvery { runs.uploadVideo(any(), large) } returns "video-id"
            coEvery { runs.create(capture(request)) } returns Run("run", "chat", RunStatus.QUEUED)
            assertTrue(runCatching { starter.start(staged) }.isFailure)
            starter.start(staged.uploadMedia(runs) {})
            assertEquals(RunContent("video", mediaId = "video-id"), request.captured.content.last())
            assertEquals(VideoUnderstandingRequest("server", "full"), request.captured.videoUnderstanding)
        }
}
