package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.features.DeskRepository
import com.gaiaframework.gaia.core.domain.features.VerifiedDeskSchedules
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.desk.DeskBriefing
import com.gaiaframework.gaia.core.model.desk.DeskBriefingSchedule
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatScheduleApprovalTest {
    @Test
    fun stopApprovalRequiresTheSameSignedInScheduleWhileRejectStaysAvailable() =
        runTest {
            val id = "3ebb960e-dde5-45a5-9882-0782d1f02b14"
            val payload =
                Json.parseToJsonElement(
                    """{"toolName":"cancel_mail_tracking","providerCallId":"call","summary":"Stop",
                       "requestedPayloadPreview":{"type":"briefing","id":"$id"}}""",
                )
            val approval = PendingRunApproval("approval", "Stop", payload)
            val state = ChatsUiState(activeRunId = "run", pendingApproval = approval)
            val expected = "run" to "approval"
            assertNull(state.approvalTarget(true))
            assertEquals(expected, state.approvalTarget(false))
            val desk = mockk<DeskRepository>()
            val schedule = DeskBriefingSchedule("google", "work", "UTC", "09:30", 12, true)
            coEvery { desk.briefings() } returns listOf(DeskBriefing(id, schedule, "scheduled"))
            var current = true
            val verified = requireNotNull(VerifiedDeskSchedules.load(approval, desk) { current })
            assertEquals(expected, state.approvalTarget(true, verified))
            current = false
            assertNull(state.approvalTarget(true, verified))
            assertEquals(expected, state.approvalTarget(false))
        }
}
