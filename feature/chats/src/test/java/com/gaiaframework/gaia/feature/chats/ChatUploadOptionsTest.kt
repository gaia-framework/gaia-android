package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.AudioUnderstandingRequest
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ChatInputLimits
import com.gaiaframework.gaia.core.model.ChatUploadReceipt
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
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatUploadOptionsTest {
    private val limits =
        ChatInputLimits(
            maxAudioDurationSeconds = 7200,
            maxAudioRecordingSeconds = 120,
            audioSegmentSeconds = 900,
            maxAudioUploadBytes = 268435456,
            maxVideoUploadBytes = 1073741824,
            uploadPartBytes = 8388608,
            maxInlineBytes = 4,
        )
    private val video = VideoUnderstandingCapabilities(listOf("client", "server"), "client", listOf("auto"), 3600, 500000000)
    private val model =
        CatalogModel(
            "media",
            "Media",
            "llm",
            inputModalities = listOf("audio", "video"),
            inputLimits = limits,
            videoUnderstanding = video,
            supportsFastMode = true,
        )
    private val old = model.copy(id = "old", inputLimits = null, videoUnderstanding = null, supportsFastMode = false)
    private val initial = ChatsUiState(selectedModel = model.id, imageCatalog = ImageCatalog(chatModels = listOf(model, old)))
    private val recording = ChatsAction.AddImage("Recording.m4a", "audio/mp4", byteArrayOf(1, 2, 3), 3_000_000)

    private fun ChatsUiState.dispatch(action: ChatsAction): ChatsUiState = ChatActionReducer.reduce(this, action, ChatDraft(null, "")).state

    @Test fun oneGibibyteIsAllowedLocallyButNeverSilentlySentUsingTheHostedRoute() {
        fun clip(size: Long) = ChatUploadSource("clip.mp4", size) { error("No eager reads") }

        val draft = initial.addUploads(listOf(clip(1073741824)))
        assertEquals(1, draft.pendingUploadCount)
        assertNull(draft.mediaIssue)
        assertNotNull(initial.addUploads(listOf(clip(1073741825))).errorMessage)
        val hosted = draft.dispatch(ChatsAction.ConfigureVideo("server"))
        assertEquals("server", hosted.chosenVideoExecution)
        assertNotNull(hosted.mediaIssue)
        assertEquals(draft.attachments, hosted.attachments)
        assertNull(hosted.dispatch(ChatsAction.ConfigureVideo("client")).mediaIssue)
        val boundary = initial.dispatch(ChatsAction.ConfigureVideo("server")).addUploads(listOf(clip(500000000)))
        assertEquals(1, boundary.pendingUploadCount)
        assertNull(boundary.mediaIssue)
    }

    @Test fun hostedLimitAppliesOnlyToNewVideosEvenWhenHistoryIncludesALargerClip() {
        val saved = RunContent("video", mediaId = "saved", fileSize = 1073741824L)
        val history = ConversationMessage("id", null, "user", null, listOf(saved), null, "chat")
        val followUp = initial.copy(messages = listOf(history)).dispatch(ChatsAction.ConfigureVideo("server"))
        assertNull(followUp.mediaIssue)
        assertEquals(VideoUnderstandingRequest("server", "auto"), followUp.videoRequest())
        val clip = ChatUploadSource("new.mp4", 500000001L) { error("No eager reads") }
        assertNotNull(followUp.addUploads(listOf(clip)).errorMessage)
        assertEquals(0, followUp.pendingUploadCount)
    }

    @Test fun longAudioAllowsOneFractionalRangeThatCanSpanSeveralSegments() {
        fun audio(seconds: Long) = ChatUploadSource("long.ogg", 268435456, "audio/ogg", seconds * 1_000_000L) { error("No eager reads") }

        val draft = initial.addUploads(listOf(audio(7200)))
        assertEquals(120, draft.recordingLimitSeconds)
        assertNull(draft.mediaIssue)
        assertNull(draft.audioRequest())
        assertNotNull(initial.addUploads(listOf(audio(7201))).errorMessage)
        val selected = draft.dispatch(ChatsAction.ConfigureAudio(MediaReviewDraft("range", "1,5", "2000.25")))
        assertEquals(AudioUnderstandingRequest(1.5, 2000.25), selected.audioRequest())
        val error = selected.addUploads(listOf(audio(20))).errorMessage
        assertTrue(error.orEmpty().contains("range"))
        assertNotNull(selected.copy(selectedModel = old.id).mediaIssue)
        assertNotNull(selected.copy(audioReview = selected.audioReview.copy(end = "7200.1")).mediaIssue)
        assertNull(selected.removeAttachment(selected.attachments.single().id).audioRequest())
    }

    @Test fun fastModeRequiresExplicitOptInForEachSupportedModel() {
        assertFalse(initial.fastModeEnabled)
        val enabled = initial.dispatch(ChatsAction.FastMode(true))
        assertTrue(enabled.fastModeEnabled)
        val previous = enabled.dispatch(ChatsAction.SelectModel(old.id))
        assertFalse(previous.fastModeEnabled)
        assertFalse(previous.dispatch(ChatsAction.FastMode(true)).fastModeEnabled)
        assertTrue(previous.dispatch(ChatsAction.SelectModel(model.id)).fastModeEnabled)
        assertFalse(enabled.dispatch(ChatsAction.FastMode(false)).fastModeEnabled)
    }

    @Test fun recordingUploadsByIdEvenIfTheUserSelectedItForAnOlderModel() =
        runTest {
            val inline = initial.copy(selectedModel = old.id).dispatch(recording)
            assertEquals(0, inline.pendingUploadCount)
            assertEquals("AQID", inline.attachments.single().base64)
            val switched = inline.dispatch(ChatsAction.SelectModel(model.id))
            assertEquals(1, switched.pendingUploadCount)
            assertNull(switched.mediaIssue)
            val repository = mockk<RunRepository>()
            coEvery { repository.uploadParts(any(), 268435456, 8388608, any()) } returns ChatUploadReceipt("saved", 3)
            val result = switched.uploadMedia(repository) {}
            assertEquals("saved", result.attachments.single().mediaId)
            assertEquals("", result.attachments.single().base64)
        }

    @Test fun recordingBypassesInlineLimitsAndPinsOnlyTheSelectedAudioAndFastModeSettings() =
        runTest {
            val runs = mockk<RunRepository>()
            val starter = ChatRunStarter(ChatDependencies(mockk(), runs, mockk(), mockk(), mockk(), mockk()))
            val chat = ConversationSummary("chat", "Test", model.id, null, null, false, null, null, null, null)
            val draft = initial.copy(selectedConversationId = chat.id, conversations = listOf(chat)).dispatch(recording)
            assertEquals(1, draft.pendingUploadCount)
            assertEquals("", draft.attachments.single().base64)
            val selected = draft.setFastMode(true).copy(audioReview = MediaReviewDraft("range", "0", "2.5"))
            val request = slot<NewRun>()
            coEvery { runs.uploadParts(any(), 268435456, 8388608, any()) } returns ChatUploadReceipt("audio-id", 3)
            coEvery { runs.create(capture(request)) } returns Run("run", "chat", RunStatus.QUEUED)
            starter.start(selected.uploadMedia(runs) {})
            assertEquals(RunContent("audio", mediaId = "audio-id"), request.captured.content.single())
            assertEquals(AudioUnderstandingRequest(0.0, 2.5), request.captured.audioUnderstanding)
            assertNull(request.captured.videoUnderstanding)
            assertEquals(true, request.captured.fastMode)
            coVerify(exactly = 0) { runs.uploadVideo(any(), any()) }
        }
}
