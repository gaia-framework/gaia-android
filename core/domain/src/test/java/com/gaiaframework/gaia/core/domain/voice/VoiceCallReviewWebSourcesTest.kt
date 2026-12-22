package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.MessageWebSource
import com.gaiaframework.gaia.core.model.MessageWebSources
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceClarificationContext
import com.gaiaframework.gaia.core.model.VoiceSessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceCallReviewWebSourcesTest {
    private val runs = mockk<RunRepository>()
    private val media = mockk<MediaRepository>()
    private val conversations = mockk<ConversationRepository>()
    private val decisions = mockk<VoiceApprovalDecisionStore>()
    private val sources =
        MessageWebSources(
            1,
            listOf(
                MessageWebSource(
                    "source",
                    "tool",
                    "https://example.com/",
                    "Observed",
                    "search_result",
                    "2026-10-20T00:00:00Z",
                    true,
                    faviconUrl = "https://example.com/site.png",
                ),
            ),
        )

    private fun reviewFixture() = Json.parseToJsonElement("""{"toolName":"fixture","providerCallId":"call","summary":"Fixture"}""")

    @Test
    fun delayedVerificationCannotReplaceHydratedCanonicalResult() =
        runTest {
            val running = pendingTask(VoiceReviewAction.Cancel("run-a"))
            val terminal =
                running.copy(
                    run = running.run.copy(status = RunStatus.COMPLETED, resultMessageId = "result"),
                    latestSequence = 8,
                )
            val content = listOf(RunContent("text", text = "Canonical answer"), RunContent("file", mediaId = "artifact"))
            val canonical = terminal.copy(partialContent = content, webSources = sources)
            val verification = CompletableDeferred<RunRecovery>()
            var reads = 0
            coEvery { runs.recovery("run-a") } coAnswers {
                when (reads++) {
                    0 -> running
                    1 -> verification.await()
                    else -> terminal
                }
            }
            coEvery { conversations.messages("conversation-a") } returns
                listOf(ConversationMessage("result", 4, "assistant", null, content, null, "conversation-a", webSources = sources))
            coEvery { decisions.pending(any()) } returns null
            val review = VoiceCallReview(runs, media, conversations, decisions)

            review.bind(backgroundScope, savedSession())
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.Cancel("run-a"))
            runCurrent()
            advanceTimeBy(2_000)
            runCurrent()

            assertEquals(
                canonical,
                review.state.value.tasks
                    .single(),
            )

            verification.complete(terminal)
            runCurrent()

            assertEquals(
                canonical,
                review.state.value.tasks
                    .single(),
            )
            advanceTimeBy(6_000)
            runCurrent()

            assertEquals(
                canonical,
                review.state.value.tasks
                    .single(),
            )
            coVerify(exactly = 3) { runs.recovery("run-a") }
            coVerify(exactly = 1) { conversations.messages("conversation-a") }
            coVerify(exactly = 0) { runs.cancel(any()) }
        }

    @Test
    fun terminalActionVerificationRetriesCanonicalHistoryBeforeStoppingPolling() {
        listOf(
            VoiceReviewAction.Cancel("run-a"),
            VoiceReviewAction.Approve("run-a", PendingRunApproval("approval", "Review", reviewFixture())),
            VoiceReviewAction.Answer("run-a", "Answer"),
        ).forEach { action ->
            runTest {
                val actionRuns = mockk<RunRepository>()
                val actionConversations = mockk<ConversationRepository>()
                val running = pendingTask(action)
                val terminal =
                    running.copy(
                        run = running.run.copy(status = RunStatus.COMPLETED, resultMessageId = "result"),
                        latestSequence = 8,
                        pendingApproval = null,
                        webSources = sources,
                    )
                coEvery { actionRuns.recovery("run-a") } returnsMany listOf(running, terminal)
                var historyAttempts = 0
                val content = listOf(RunContent("text", text = "Canonical answer"), RunContent("file", mediaId = "artifact"))
                coEvery { actionConversations.messages("conversation-a") } answers {
                    if (historyAttempts++ == 0) {
                        emptyList()
                    } else {
                        listOf(ConversationMessage("result", 4, "assistant", null, content, null, "conversation-a", webSources = sources))
                    }
                }
                coEvery { decisions.pending(any()) } returns null
                val review = VoiceCallReview(actionRuns, media, actionConversations, decisions)

                review.bind(backgroundScope, savedSession())
                runCurrent()
                review.act(backgroundScope, action)
                runCurrent()

                assertTrue(
                    review.state.value.tasks
                        .single()
                        .partialContent
                        .isEmpty(),
                )

                advanceTimeBy(6_000)
                runCurrent()

                assertEquals(
                    content,
                    review.state.value.tasks
                        .single()
                        .partialContent,
                )
                coVerify(exactly = 2) { actionConversations.messages("conversation-a") }
                coVerify(exactly = 4) { actionRuns.recovery("run-a") }
                coVerify(exactly = 0) { actionRuns.cancel(any()) }
                coVerify(exactly = 0) { actionRuns.approve(any(), any()) }
                coVerify(exactly = 0) { actionRuns.answerVoiceClarification(any(), any(), any()) }
            }
        }
    }

    @Test
    fun sourceOnlyFinalAnswerStopsPollingAfterCanonicalHydration() =
        runTest {
            coEvery { runs.recovery("run-a") } returns
                RunRecovery(Run("run-a", "conversation-a", RunStatus.COMPLETED, "result"), 8, emptyList(), null)
            coEvery { conversations.messages("conversation-a") } returns
                listOf(ConversationMessage("result", 4, "assistant", null, emptyList(), null, "conversation-a", webSources = sources))
            coEvery { decisions.pending(any()) } returns null
            val review = VoiceCallReview(runs, media, conversations, decisions)
            review.bind(backgroundScope, savedSession())
            runCurrent()
            advanceTimeBy(6_000)
            runCurrent()

            assertEquals(
                sources,
                review.state.value.tasks
                    .single()
                    .webSources,
            )
            coVerify(exactly = 1) { runs.recovery("run-a") }
            coVerify(exactly = 1) { conversations.messages("conversation-a") }
        }

    private fun savedSession() =
        MutableStateFlow(VoiceSessionState(sessionId = "session-a", conversationId = "conversation-a", taskRunIds = listOf("run-a")))

    private fun pendingTask(action: VoiceReviewAction) =
        RunRecovery(
            Run("run-a", "conversation-a", RunStatus.WAITING_FOR_APPROVAL),
            7,
            emptyList(),
            PendingRunApproval("approval", "Review", reviewFixture()),
            voiceContext =
                if (action is VoiceReviewAction.Answer) {
                    VoiceClarificationContext("session-a", "task", 1, "hold", "Question")
                } else {
                    null
                },
        )
}
