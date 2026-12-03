package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceRecording
import com.gaiaframework.gaia.core.model.VoiceSessionSnapshot
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSessionHistoryTest {
    private val repository = mockk<VoiceRepository>()
    private val runs = mockk<RunRepository>()
    private val media = mockk<MediaRepository>()
    private val conversations = mockk<ConversationRepository>()
    private val decisions = mockk<VoiceApprovalDecisionStore>()
    private val review = VoiceCallReview(runs, media, conversations, decisions)

    @Test
    fun savedRecordingsAndCaptionsLoadWithoutActivatingVoiceAndCloseDoesNotCancelWork() =
        runTest {
            coEvery { repository.session("saved") } returns snapshot("saved").copy(durationSeconds = 15)
            coEvery { repository.recordings("saved") } returns listOf(recording("saved"))
            val history = VoiceSessionHistory(repository, review)
            history.bind(backgroundScope)
            history.open(backgroundScope, "saved", "conversation")
            runCurrent()

            assertTrue(history.visible.value)
            assertEquals(VoiceConnectionState.IDLE, history.state.value.connection)
            assertFalse(history.state.value.recordingActive)
            assertEquals(15L, history.state.value.durationSeconds)
            assertEquals(
                "media",
                history.state.value.recordings
                    .single()
                    .mediaId,
            )
            assertEquals(
                "Spoken earlier",
                history.state.value.captions
                    .single()
                    .text,
            )
            history.close()
            runCurrent()
            assertFalse(history.visible.value)
            assertEquals(0L, history.state.value.durationSeconds)
            assertTrue(
                history.state.value.recordings
                    .isEmpty(),
            )
            coVerify(exactly = 0) { runs.cancel(any()) }
        }

    @Test
    fun foreignAndLateResponsesCannotPopulateTheCurrentSavedSession() =
        runTest {
            val late = CompletableDeferred<Unit>()
            coEvery { repository.session("old") } coAnswers {
                withContext(NonCancellable) { late.await() }
                snapshot("old")
            }
            coEvery { repository.recordings(any()) } answers { listOf(recording(firstArg())) }
            coEvery { repository.session("new") } returns snapshot("new")

            val history = VoiceSessionHistory(repository, review)
            history.bind(backgroundScope)
            history.open(backgroundScope, "old", "conversation")
            runCurrent()
            history.open(backgroundScope, "new", "conversation")
            runCurrent()
            late.complete(Unit)
            runCurrent()

            assertEquals("new", history.state.value.sessionId)
            coEvery { repository.session("foreign") } returns snapshot("foreign").copy(conversationId = "another-owner")
            history.open(backgroundScope, "foreign", "conversation")
            runCurrent()
            assertTrue(
                history.state.value.recordings
                    .isEmpty(),
            )
            assertTrue(
                history.state.value.error
                    .orEmpty()
                    .isNotBlank(),
            )
            coVerify(exactly = 0) { repository.recordings("foreign") }
        }

    private fun snapshot(id: String) =
        VoiceSessionSnapshot(
            id,
            "conversation",
            "closed",
            1,
            1,
            listOf(VoiceCaption("entry", "message", "assistant", "Spoken earlier", 2, 0, 1)),
            emptyList(),
        )

    private fun recording(id: String) =
        VoiceRecording(
            "recording",
            id,
            1,
            0,
            "assistant",
            "available",
            0.0,
            1000.0,
            "media",
            "gaia_clock",
            "generated",
        )
}
