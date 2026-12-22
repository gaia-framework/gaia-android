package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MessageWebSource
import com.gaiaframework.gaia.core.model.MessageWebSources
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceRecording
import com.gaiaframework.gaia.core.model.VoiceSessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceCallReviewTest {
    private val runs = mockk<RunRepository>()
    private val media = mockk<MediaRepository>()
    private val conversations = mockk<ConversationRepository>()
    private val decisions = Decisions()

    private fun reviewFixture() = Json.parseToJsonElement("""{"toolName":"fixture","providerCallId":"call","summary":"Fixture"}""")

    @Test
    fun terminalContentReplacesPartialTextAndArtifactActionsUseOnlyTheCurrentTaskMedia() =
        runTest {
            coEvery { runs.recovery("run-a") } returns
                RunRecovery(
                    Run("run-a", "conversation-a", RunStatus.COMPLETED, "result"),
                    8,
                    listOf(RunContent("text", text = "Working")),
                    null,
                )
            val file = RunContent("file", mediaId = "artifact", fileName = "report.txt")
            val sources =
                MessageWebSources(
                    1,
                    listOf(
                        MessageWebSource(
                            "source",
                            "tool",
                            "https://example.com/",
                            "Observed",
                            "extracted_page",
                            "2026-10-20T00:00:00Z",
                            true,
                        ),
                    ),
                )
            coEvery { conversations.messages("conversation-a") } returns
                listOf(
                    ConversationMessage("result", 4, "assistant", null, listOf(file), null, "conversation-a", webSources = sources),
                )
            coEvery { media.export("artifact") } returns MediaExport("content://gaia/temporary", "report.txt", "text/plain")
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()

            assertEquals(
                listOf(file),
                review.state.value.tasks
                    .single()
                    .partialContent,
            )
            assertEquals(
                sources,
                review.state.value.tasks
                    .single()
                    .webSources,
            )
            review.act(backgroundScope, VoiceReviewAction.OpenArtifact("foreign-run", "artifact"))
            review.act(backgroundScope, VoiceReviewAction.OpenArtifact("run-a", "foreign-media"))
            runCurrent()
            coVerify(exactly = 0) { media.export(any()) }
            review.act(backgroundScope, VoiceReviewAction.OpenArtifact("run-a", "artifact"))
            runCurrent()
            assertEquals(
                "content://gaia/temporary",
                review.state.value.artifact
                    ?.contentUri,
            )
            review.act(backgroundScope, VoiceReviewAction.ArtifactOpened)
            assertNull(review.state.value.artifact)
        }

    @Test
    fun playlistRefreshesEverySegmentAndFencesDuplicateCompletionAndLateResults() =
        runTest {
            val recordings =
                listOf("one", "two").mapIndexed { index, id ->
                    VoiceRecording(id, "session-a", index + 1, 0, "full_call", "available", 100.0, 200.0, id, "gaia_monotonic", "generated")
                }
            val session =
                MutableStateFlow(VoiceSessionState(sessionId = "session-a", conversationId = "conversation-a", recordings = recordings))

            fun item(id: String) = MediaItem(id, id, "audio", "https://media.test/$id.wav", null, status = "ready")
            coEvery { media.media("one") } returns item("one")
            val second = CompletableDeferred<MediaItem>()
            coEvery { media.media("two") } coAnswers { second.await() }
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, session)
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.ReplayMany(listOf("one", "two")))
            runCurrent()

            assertEquals("https://media.test/one.wav", review.state.value.playbackUrl)

            val revision = review.state.value.playbackRevision
            review.act(backgroundScope, VoiceReviewAction.PlaybackEnded(revision))
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.PlaybackEnded(revision))
            runCurrent()
            coVerify(exactly = 1) { media.media("two") }
            review.act(backgroundScope, VoiceReviewAction.StopReplay)
            second.complete(item("two"))
            runCurrent()

            assertNull(review.state.value.playbackUrl)
        }

    @Test
    fun lateCompletionCannotAdvanceANewReplay() =
        runTest {
            val recording =
                VoiceRecording(
                    "recording",
                    "session-a",
                    1,
                    0,
                    "full_call",
                    "available",
                    0.0,
                    5000.0,
                    "media",
                    "gaia_monotonic",
                    "generated",
                )
            val session =
                MutableStateFlow(
                    VoiceSessionState(sessionId = "session-a", conversationId = "conversation-a", recordings = listOf(recording)),
                )
            val first = MediaItem("media", "media", "audio", "https://media.test/first.wav", null, status = "ready")
            val replacement = CompletableDeferred<MediaItem>()
            coEvery { media.media("media") } returns first
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, session)
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.Replay("media"))
            runCurrent()
            val oldRevision = review.state.value.playbackRevision
            coEvery { media.media("media") } coAnswers { replacement.await() }
            review.act(backgroundScope, VoiceReviewAction.StopReplay)
            review.act(backgroundScope, VoiceReviewAction.Replay("media"))
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.PlaybackEnded(oldRevision))
            runCurrent()

            assertTrue(review.state.value.playbackActive)
            replacement.complete(first.copy(previewUrl = "https://media.test/replacement.wav"))
            runCurrent()
            assertEquals("https://media.test/replacement.wav", review.state.value.playbackUrl)
            assertTrue(review.state.value.playbackActive)
            coVerify(exactly = 2) { media.media("media") }
        }

    @Test
    fun replayFailureStopsOnlyItsCurrentPlaylistAndRequiresAnExplicitRetry() =
        runTest {
            val recordings =
                listOf("one", "two").mapIndexed { index, id ->
                    VoiceRecording(id, "session-a", index + 1, 0, "full_call", "available", 100.0, 200.0, id, "gaia_monotonic", "generated")
                }
            val session =
                MutableStateFlow(VoiceSessionState(sessionId = "session-a", conversationId = "conversation-a", recordings = recordings))
            coEvery { media.media("one") } returns MediaItem("one", "one", "audio", "https://media.test/one.wav", null, status = "ready")
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, session)
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.ReplayMany(listOf("one", "two")))
            runCurrent()
            val oldRevision = review.state.value.playbackRevision
            review.act(backgroundScope, VoiceReviewAction.PlaybackFailed(oldRevision))
            runCurrent()

            assertNull(review.state.value.playbackUrl)
            assertEquals(false, review.state.value.playbackActive)
            assertEquals("Audio playback is temporarily unavailable. Tap Play to retry.", review.state.value.error)
            coVerify(exactly = 0) { media.media("two") }
            review.act(backgroundScope, VoiceReviewAction.Replay("one"))
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.PlaybackFailed(oldRevision))
            runCurrent()
            assertTrue(review.state.value.playbackActive)
            assertNull(review.state.value.error)
            assertEquals("https://media.test/one.wav", review.state.value.playbackUrl)
            coVerify(exactly = 2) { media.media("one") }
        }

    @Test
    fun exportRejectsObsoletePickerResultsAndCancelsOnLogout() =
        runTest {
            val voices = mockk<VoiceRepository>()
            val pending = CompletableDeferred<Unit>()
            coEvery { voices.exportRecordings(any(), any(), any()) } coAnswers { pending.await() }
            val session = MutableStateFlow(VoiceSessionState(sessionId = "session-a", conversationId = "conversation-a"))
            val review = VoiceCallReview(runs, media, conversations, decisions, voices)
            review.bind(backgroundScope, session)
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.Export("old-session", "full_call", "content://selected"))
            runCurrent()
            coVerify(exactly = 0) { voices.exportRecordings(any(), any(), any()) }
            review.act(backgroundScope, VoiceReviewAction.Export("session-a", "full_call", "content://selected"))
            runCurrent()

            assertTrue(review.state.value.exporting)
            session.value = VoiceSessionState()
            runCurrent()
            assertEquals(VoiceReviewState(), review.state.value)
            pending.complete(Unit)
            runCurrent()
            assertEquals(VoiceReviewState(), review.state.value)
        }

    @Test
    fun endedCallKeepsExactPendingApprovalAndRejectsObsoleteApprovalIds() =
        runTest {
            val current =
                RunRecovery(
                    Run("run-a", "conversation-a", RunStatus.WAITING_FOR_APPROVAL),
                    5,
                    emptyList(),
                    PendingRunApproval("approval-current", "Test action", reviewFixture()),
                )
            coEvery { runs.recovery("run-a") } returns current
            coEvery { runs.approve("run-a", "approval-current") } returns Unit
            val session =
                MutableStateFlow(
                    VoiceSessionState(
                        sessionId = "session-a",
                        conversationId = "conversation-a",
                        taskRunIds = listOf("run-a"),
                        connection = VoiceConnectionState.ACTIVE,
                    ),
                )
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, session)
            runCurrent()
            session.value = session.value.copy(connection = VoiceConnectionState.IDLE)
            runCurrent()

            assertEquals(
                "approval-current",
                review.state.value.tasks
                    .single()
                    .pendingApproval
                    ?.approvalRequestId,
            )
            val obsolete = checkNotNull(current.pendingApproval).copy(approvalRequestId = "approval-obsolete")
            review.act(backgroundScope, VoiceReviewAction.Approve("run-a", obsolete))
            runCurrent()
            coVerify(exactly = 0) { runs.approve(any(), any()) }
            coVerify(exactly = 0) { runs.cancel(any()) }
            review.act(backgroundScope, VoiceReviewAction.Approve("run-a", checkNotNull(pending().pendingApproval)))
            runCurrent()
            coVerify(exactly = 1) { runs.approve("run-a", "approval-current") }
        }

    @Test
    fun signedOutSessionClearsTaskAndPlaybackReadModels() =
        runTest {
            coEvery { runs.recovery("run-a") } returns RunRecovery(Run("run-a", "conversation-a", RunStatus.RUNNING), 1, emptyList(), null)
            val session =
                MutableStateFlow(
                    VoiceSessionState(sessionId = "session-a", conversationId = "conversation-a", taskRunIds = listOf("run-a")),
                )
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, session)
            runCurrent()

            assertEquals(1, review.state.value.tasks.size)
            session.value = VoiceSessionState()
            runCurrent()
            assertEquals(VoiceReviewState(), review.state.value)
        }

    @Test
    fun changedArgumentsArePublishedForReviewBeforeAnyApprovalSubmission() =
        runTest {
            val original = pending()
            coEvery { runs.recovery("run-a") } returns original
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            val changed =
                original.copy(
                    latestSequence = 6,
                    pendingApproval = original.pendingApproval!!.copy(payload = JsonPrimitive("changed")),
                )
            coEvery { runs.recovery("run-a") } returns changed
            review.act(backgroundScope, VoiceReviewAction.Approve("run-a", checkNotNull(pending().pendingApproval)))
            runCurrent()
            coVerify(exactly = 0) { runs.approve(any(), any()) }
            assertEquals(
                changed,
                review.state.value.tasks
                    .single(),
            )
            assertTrue(
                review.state.value.error
                    .orEmpty()
                    .contains("approval changed"),
            )
            assertNull(decisions.pending("run-a"))
        }

    @Test
    fun uncertainDecisionSurvivesViewReplacementUntilCanonicalResolution() =
        runTest {
            coEvery { runs.recovery("run-a") } returns pending()
            coEvery { runs.approve("run-a", "approval-current") } throws IOException("Lost response")
            val first = VoiceCallReview(runs, media, conversations, decisions)
            first.bind(backgroundScope, savedSession())
            runCurrent()
            first.act(backgroundScope, VoiceReviewAction.Approve("run-a", checkNotNull(pending().pendingApproval)))
            runCurrent()

            assertEquals("approval-current", decisions.pending("run-a"))

            val restored = VoiceCallReview(runs, media, conversations, decisions)
            restored.bind(backgroundScope, savedSession())
            runCurrent()

            assertTrue("run-a" in restored.state.value.unconfirmedDecisions)
            restored.act(backgroundScope, VoiceReviewAction.Approve("run-a", checkNotNull(pending().pendingApproval)))
            runCurrent()
            coVerify(exactly = 1) { runs.approve(any(), any()) }

            val terminal =
                pending().copy(
                    run = Run("run-a", "conversation-a", RunStatus.COMPLETED),
                    latestSequence = 8,
                    pendingApproval = null,
                )
            coEvery { runs.recovery("run-a") } returns terminal
            testScheduler.advanceTimeBy(2_001)
            runCurrent()
            assertNull(decisions.pending("run-a"))
            assertTrue(
                restored.state.value.unconfirmedDecisions
                    .isEmpty(),
            )
        }

    @Test
    fun foreignRecoveryIsRejectedBeforeAnyResultOrToolRequest() =
        runTest {
            coEvery { runs.recovery("run-a") } returns
                pending().copy(run = Run("foreign", "foreign-conversation", RunStatus.COMPLETED, "message"))
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()

            assertTrue(
                review.state.value.tasks
                    .isEmpty(),
            )
            coVerify(exactly = 0) { conversations.messages(any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    @Test
    fun clarificationAcknowledgmentClearsDraftAndChangedHoldBlocksObsoleteAnswer() =
        runTest {
            val context =
                com.gaiaframework.gaia.core.model
                    .VoiceClarificationContext("session-a", "task", 1, "hold", "Which city?")
            val original = pending().copy(pendingApproval = null, statusDetail = "waiting_for_voice_context", voiceContext = context)
            coEvery { runs.recovery("run-a") } returns original
            coEvery { runs.answerVoiceClarification(any(), any(), any()) } returns Unit
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.AnswerDraft("run-a", "Monroe"))
            val changed = original.copy(latestSequence = 6, voiceContext = context.copy(holdId = "new-hold"))
            coEvery { runs.recovery("run-a") } returns changed
            review.act(backgroundScope, VoiceReviewAction.Answer("run-a", "Monroe"))
            runCurrent()
            coVerify(exactly = 0) { runs.answerVoiceClarification(any(), any(), any()) }

            assertEquals("Monroe", review.state.value.answerDrafts["run-a"])
            review.act(backgroundScope, VoiceReviewAction.Answer("run-a", "Monroe"))
            runCurrent()
            coVerify(exactly = 1) { runs.answerVoiceClarification(changed.voiceContext!!, "Monroe", any()) }
            assertNull(review.state.value.answerDrafts["run-a"])
            assertTrue("run-a" in review.state.value.unconfirmedAnswers)
        }

    @Test
    fun uncertainClarificationIsNotRepeatedAcrossReviewReplacement() =
        runTest {
            val context =
                com.gaiaframework.gaia.core.model
                    .VoiceClarificationContext("session-a", "task", 1, "hold", "Which city?")
            val original = pending().copy(pendingApproval = null, statusDetail = "waiting_for_voice_context", voiceContext = context)
            coEvery { runs.recovery("run-a") } returns original
            coEvery { runs.answerVoiceClarification(any(), any(), any()) } throws IOException("Lost response")
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.AnswerDraft("run-a", "Monroe"))
            review.act(backgroundScope, VoiceReviewAction.Answer("run-a", "Monroe"))
            runCurrent()

            assertEquals("Monroe", review.state.value.answerDrafts["run-a"])

            val restored = VoiceCallReview(runs, media, conversations, decisions)
            restored.bind(backgroundScope, savedSession())
            runCurrent()
            restored.act(backgroundScope, VoiceReviewAction.Answer("run-a", "Another city"))
            runCurrent()
            coVerify(exactly = 1) { runs.answerVoiceClarification(any(), any(), any()) }

            assertTrue("run-a" in restored.state.value.unconfirmedAnswers)
            coEvery { runs.recovery("run-a") } returns original.copy(latestSequence = 7, voiceContext = null, statusDetail = null)
            testScheduler.advanceTimeBy(2_001)
            runCurrent()
            assertTrue(
                restored.state.value.unconfirmedAnswers
                    .isEmpty(),
            )
        }

    @Test
    fun failedClarificationReceiptAllowsNewInputOnlyAfterExactCommandConfirmation() =
        runTest {
            val context =
                com.gaiaframework.gaia.core.model
                    .VoiceClarificationContext("session-a", "task", 1, "hold", "Which city?")
            val original = pending().copy(pendingApproval = null, statusDetail = "waiting_for_voice_context", voiceContext = context)
            coEvery { runs.recovery("run-a") } returns original
            var command: String? = null
            coEvery { runs.answerVoiceClarification(any(), any(), any()) } answers { command = thirdArg() }
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.Answer("run-a", "Monroe"))
            runCurrent()

            assertTrue("run-a" in review.state.value.unconfirmedAnswers)

            val failure =
                com.gaiaframework.gaia.core.model
                    .VoiceClarificationAnswerFailure("old-command")
            coEvery { runs.recovery("run-a") } returns original.copy(voiceContext = context.copy(answerFailure = failure))
            testScheduler.advanceTimeBy(2_001)
            runCurrent()

            assertTrue("run-a" in review.state.value.unconfirmedAnswers)
            coEvery { runs.recovery("run-a") } returns
                original.copy(
                    voiceContext = context.copy(answerFailure = failure.copy(commandId = checkNotNull(command))),
                )
            testScheduler.advanceTimeBy(2_001)
            runCurrent()
            assertTrue(
                review.state.value.unconfirmedAnswers
                    .isEmpty(),
            )
            coVerify(exactly = 1) { runs.answerVoiceClarification(any(), any(), any()) }
            assertTrue(
                review.state.value.error
                    .orEmpty()
                    .contains("could not interpret"),
            )
        }

    @Test
    fun approvalWaitStillProjectsAndAnswersTheExactCurrentHoldWithoutApproval() =
        runTest {
            val held = heldApproval()

            assertTrue(held.needsVoiceClarification())
            coEvery { runs.recovery("run-a") } returns held
            coEvery { runs.answerVoiceClarification(any(), any(), any()) } returns Unit

            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.Answer("run-a", "Monroe"))
            runCurrent()
            coVerify(exactly = 1) { runs.answerVoiceClarification(held.voiceContext!!, "Monroe", any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }

            assertEquals(
                held.pendingApproval,
                review.state.value.tasks
                    .single()
                    .pendingApproval,
            )
            assertTrue("run-a" in review.state.value.unconfirmedAnswers)
        }

    @Test
    fun heldApprovalBlocksApproveButKeepsRejectAndCancelIndependent() =
        runTest {
            coEvery { runs.recovery("run-a") } returns heldApproval()
            coEvery { runs.reject("run-a", "approval-current") } returns Unit
            coEvery { runs.cancel("run-a") } returns Unit
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.Approve("run-a", checkNotNull(pending().pendingApproval)))
            runCurrent()

            assertNull(decisions.pending("run-a"))
            review.act(backgroundScope, VoiceReviewAction.Reject("run-a", checkNotNull(pending().pendingApproval)))
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.Cancel("run-a"))
            runCurrent()
            coVerify(exactly = 0) { runs.approve(any(), any()) }
            coVerify(exactly = 1) { runs.reject("run-a", "approval-current") }
            coVerify(exactly = 1) { runs.cancel("run-a") }
            coVerify(exactly = 0) { runs.answerVoiceClarification(any(), any(), any()) }
        }

    @Test
    fun holdArrivingDuringFreshApprovalReadBlocksSubmissionBeforeClaim() =
        runTest {
            coEvery { runs.recovery("run-a") } returns pending()
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            val held = heldApproval().copy(latestSequence = 6)
            coEvery { runs.recovery("run-a") } returns held
            review.act(backgroundScope, VoiceReviewAction.Approve("run-a", checkNotNull(pending().pendingApproval)))
            runCurrent()
            coVerify(exactly = 0) { runs.approve(any(), any()) }

            assertNull(decisions.pending("run-a"))
            assertEquals(
                held,
                review.state.value.tasks
                    .single(),
            )
            assertTrue(
                review.state.value.error
                    .orEmpty()
                    .contains("current question"),
            )
        }

    @Test
    fun resolvedHoldRestoresExactApprovalWithoutResubmittingTheAnswer() =
        runTest {
            coEvery { runs.recovery("run-a") } returns heldApproval()
            coEvery { runs.answerVoiceClarification(any(), any(), any()) } returns Unit
            coEvery { runs.approve("run-a", "approval-current") } returns Unit
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.Answer("run-a", "Monroe"))
            runCurrent()
            coEvery { runs.recovery("run-a") } returns pending().copy(latestSequence = 6)
            testScheduler.advanceTimeBy(2_001)
            runCurrent()

            assertTrue(
                review.state.value.unconfirmedAnswers
                    .isEmpty(),
            )
            review.act(backgroundScope, VoiceReviewAction.Approve("run-a", checkNotNull(pending().pendingApproval)))
            runCurrent()
            coVerify(exactly = 1) { runs.approve("run-a", "approval-current") }
            coVerify(exactly = 1) { runs.answerVoiceClarification(any(), any(), any()) }
        }

    @Test
    fun changedHoldRevisionPreservesDraftAndRequiresFreshExactAnswer() =
        runTest {
            val original = heldApproval()
            coEvery { runs.recovery("run-a") } returns original
            coEvery { runs.answerVoiceClarification(any(), any(), any()) } returns Unit
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.AnswerDraft("run-a", "Monroe"))
            val changed = original.copy(latestSequence = 6, voiceContext = original.voiceContext!!.copy(taskRevision = 2))
            coEvery { runs.recovery("run-a") } returns changed
            review.act(backgroundScope, VoiceReviewAction.Answer("run-a", "Monroe"))
            runCurrent()
            coVerify(exactly = 0) { runs.answerVoiceClarification(any(), any(), any()) }

            assertEquals("Monroe", review.state.value.answerDrafts["run-a"])
            review.act(backgroundScope, VoiceReviewAction.Answer("run-a", "Monroe"))
            runCurrent()
            coVerify(exactly = 1) { runs.answerVoiceClarification(changed.voiceContext!!, "Monroe", any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
            assertEquals(
                original.pendingApproval,
                review.state.value.tasks
                    .single()
                    .pendingApproval,
            )
        }

    @Test
    fun invalidAndTerminalContextsCannotProjectAClarification() {
        val held = heldApproval()
        val invalid = held.copy(voiceContext = held.voiceContext!!.copy(taskRevision = 0))

        assertEquals(false, invalid.needsVoiceClarification())
        listOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED).forEach { status ->
            assertEquals(false, held.copy(run = held.run.copy(status = status)).needsVoiceClarification())
        }
    }

    @Test
    fun terminalFreshRecoveryCannotSubmitAnObsoleteHoldAnswer() =
        runTest {
            val held = heldApproval()
            coEvery { runs.recovery("run-a") } returns held
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            coEvery { runs.recovery("run-a") } returns
                held.copy(
                    latestSequence = 6,
                    run = held.run.copy(status = RunStatus.CANCELLED),
                )
            review.act(backgroundScope, VoiceReviewAction.Answer("run-a", "Monroe"))
            runCurrent()
            coVerify(exactly = 0) { runs.answerVoiceClarification(any(), any(), any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }

            assertNull(decisions.pending("clarification:run-a"))
        }

    private fun heldApproval() =
        pending().copy(
            statusDetail = "waiting_for_approval",
            voiceContext =
                com.gaiaframework.gaia.core.model
                    .VoiceClarificationContext("session-a", "task", 1, "hold", "Which city?"),
        )

    private fun pending() =
        RunRecovery(
            Run("run-a", "conversation-a", RunStatus.WAITING_FOR_APPROVAL),
            5,
            emptyList(),
            PendingRunApproval("approval-current", "Test action", reviewFixture()),
        )

    private fun savedSession() =
        MutableStateFlow(VoiceSessionState(sessionId = "session-a", conversationId = "conversation-a", taskRunIds = listOf("run-a")))

    private class Decisions : VoiceApprovalDecisionStore {
        private val pending = mutableMapOf<String, String>()

        override suspend fun pending(runId: String) = pending[runId]

        override suspend fun claim(
            runId: String,
            approvalId: String,
        ): Boolean {
            if (pending.containsKey(runId)) return false
            pending[runId] = approvalId
            return true
        }

        override suspend fun clear(
            runId: String,
            approvalId: String,
        ) {
            if (pending[runId] == approvalId) pending.remove(runId)
        }
    }
}
