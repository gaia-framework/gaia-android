package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceSessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceDeskReviewTest {
    private fun briefing(hour: String): RunRecovery {
        val preview =
            """{"provider":"google","providerAccountId":"work","timeZone":"UTC",
                "localTime":"$hour:00","lookbackHours":24,"weekdaysOnly":true}"""
        val payload =
            Json.parseToJsonElement(
                """{"toolName":"schedule_mail_briefing","providerCallId":"call","summary":"Briefing","requestedPayloadPreview":$preview}""",
            )
        return RunRecovery(
            Run("run-a", "conversation-a", RunStatus.WAITING_FOR_APPROVAL),
            5,
            emptyList(),
            PendingRunApproval("approval-current", "Desk", payload),
        )
    }

    @Test
    fun changedBriefingBetweenRenderingAndTappingCannotBeApprovedOrRejectedWithTheOldCard() =
        runTest {
            val rendered = startBriefing()
            observeReplacement()
            review.act(backgroundScope, VoiceReviewAction.Approve("run-a", rendered))
            runCurrent()
            review.act(backgroundScope, VoiceReviewAction.Reject("run-a", rendered))
            runCurrent()
            coVerify(exactly = 0) { decisions.claim(any(), any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
            coVerify(exactly = 0) { runs.reject(any(), any()) }

            val updated = requireNotNull(displayedTask().pendingApproval)
            review.act(backgroundScope, VoiceReviewAction.Approve("run-a", updated))
            runCurrent()
            coVerify(exactly = 1) { runs.approve("run-a", "approval-current") }
        }

    @Test
    fun slowerVerificationCannotOverrideANewerObservedBriefing() =
        runTest {
            val rendered = startBriefing()
            val pending = CompletableDeferred<RunRecovery>()
            coEvery { runs.recovery("run-a") } coAnswers { pending.await() }
            review.act(backgroundScope, VoiceReviewAction.Approve("run-a", rendered))
            runCurrent()
            observeReplacement()
            pending.complete(briefing("09"))
            runCurrent()
            coVerify(exactly = 0) { decisions.claim(any(), any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    @Test
    fun changedBriefingDuringDecisionClaimReleasesTheUnsentClaim() =
        runTest {
            val rendered = startBriefing()
            val pending = CompletableDeferred<Boolean>()
            coEvery { decisions.claim(any(), any()) } coAnswers { pending.await() }
            review.act(backgroundScope, VoiceReviewAction.Approve("run-a", rendered))
            runCurrent()
            observeReplacement()
            pending.complete(true)
            runCurrent()
            coVerify(exactly = 1) { decisions.clear("run-a", "approval-current") }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    private val runs = mockk<RunRepository>(relaxed = true)
    private val decisions = mockk<VoiceApprovalDecisionStore>(relaxed = true)
    private val review = VoiceCallReview(runs, mockk(), mockk(), decisions)

    private fun TestScope.startBriefing(): PendingRunApproval {
        coEvery { decisions.claim(any(), any()) } returns true
        coEvery { decisions.pending(any()) } returns null
        coEvery { runs.recovery("run-a") } returns briefing("09")
        val session = VoiceSessionState(sessionId = "session-a", conversationId = "conversation-a", taskRunIds = listOf("run-a"))
        review.bind(backgroundScope, MutableStateFlow(session))
        runCurrent()
        return requireNotNull(displayedTask().pendingApproval)
    }

    private fun displayedTask() =
        review.state.value.tasks
            .single()

    private fun TestScope.observeReplacement() {
        val updated = briefing("12").copy(latestSequence = 6)
        coEvery { runs.recovery("run-a") } returns updated
        testScheduler.advanceTimeBy(2_001)
        assertEquals(updated, displayedTask())
    }

    @Test
    fun deskToolCannotObtainAGenericApprovalFromVoice() {
        val tools =
            listOf(
                "prepare_desk_item",
                "prepare_desk_mail",
                "prepare_desk_action",
                "track_mail_reply",
                "schedule_mail_briefing",
                "cancel_mail_tracking",
            )
        for (tool in tools) {
            verifyDeskGate(tool)
        }
    }

    @Test
    fun stopRequestRequiresScheduleVerificationEvenWhenTypeAndIdArePresent() {
        val preview = """{"type":"briefing","id":"3ebb960e-dde5-45a5-9882-0782d1f02b14"}"""
        verifyDeskGate("cancel_mail_tracking", preview)
    }

    private fun verifyDeskGate(
        tool: String,
        preview: String = "null",
    ) = runTest {
        val payload =
            Json.parseToJsonElement(
                """{"toolName":"$tool","providerCallId":"call","summary":"Approve now","requestedPayloadPreview":$preview}""",
            )
        val task =
            RunRecovery(
                Run("run-a", "conversation-a", RunStatus.WAITING_FOR_APPROVAL),
                5,
                emptyList(),
                PendingRunApproval("approval-current", "Desk", payload),
            )
        val state =
            MutableStateFlow(
                VoiceSessionState(sessionId = "session-a", conversationId = "conversation-a", taskRunIds = listOf("run-a")),
            )
        val runs = mockk<RunRepository>()
        val decisions = mockk<VoiceApprovalDecisionStore>(relaxed = true)
        coEvery { runs.recovery("run-a") } returns task
        val review = VoiceCallReview(runs, mockk(), mockk(), decisions)
        review.bind(backgroundScope, state)
        runCurrent()
        review.act(backgroundScope, VoiceReviewAction.Approve("run-a", checkNotNull(task.pendingApproval)))
        runCurrent()
        coVerify(exactly = 0) { decisions.claim(any(), any()) }
        coVerify(exactly = 0) { runs.approve(any(), any()) }
    }
}
