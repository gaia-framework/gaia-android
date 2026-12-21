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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceDeskReviewTest {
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
        review.act(backgroundScope, VoiceReviewAction.Approve("run-a", "approval-current"))
        runCurrent()
        coVerify(exactly = 0) { decisions.claim(any(), any()) }
        coVerify(exactly = 0) { runs.approve(any(), any()) }
    }
}
