package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.domain.features.DeskRepository
import com.gaiaframework.gaia.core.domain.features.VerifiedDeskSchedules
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.desk.DeskBriefing
import com.gaiaframework.gaia.core.model.desk.DeskBriefingSchedule
import com.gaiaframework.gaia.core.model.desk.DeskFollowUp
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskScheduleReviewTest {
    private val desk = mockk<DeskRepository>()
    private val id = "3ebb960e-dde5-45a5-9882-0782d1f02b14"
    private val schedule = DeskBriefingSchedule("google", "work", "America/New_York", "09:30", 12, true)
    private val briefing = DeskBriefing(id, schedule, "scheduled")
    private val reply = DeskFollowUp(id, "microsoft", "home", "thread", "name@example.test", "2030-04-20T10:15Z", "UTC", "waiting")

    private fun call(type: String): JsonObject {
        val payload =
            """{"toolName":"cancel_mail_tracking","summary":"Stop","providerCallId":"call-$type",
               "requestedPayloadPreview":{"type":"$type","id":"$id"}}"""
        return Json.parseToJsonElement(payload).jsonObject
    }

    @Test
    fun bothKindsNeedTheirOwnRecordAndTheEntireCurrentRequest() =
        runTest {
            val stopBriefing = call("briefing")
            val stopReply = call("followUp")
            val request = PendingRunApproval("approval", "Stop", JsonArray(listOf(stopBriefing, stopReply)))
            assertFalse(request.canReviewSensitiveCalls())
            assertFalse(requireNotNull(reviewedCall(stopReply)).complete)
            coEvery { desk.briefings() } returns listOf(briefing)
            coEvery { desk.followUps() } returns emptyList()
            assertNull(VerifiedDeskSchedules.load(request, desk) { true })
            coEvery { desk.followUps() } returns listOf(reply)
            var signedIn = true
            val verified = requireNotNull(VerifiedDeskSchedules.load(request, desk) { signedIn })
            assertTrue(request.canReviewSensitiveCalls(verified))
            val briefingFields = requireNotNull(reviewedCall(stopBriefing, verified)).fields.toMap()
            assertEquals("Gmail · work", briefingFields["Mailbox"])
            assertEquals("09:30", briefingFields["Local time"])
            assertEquals("Weekdays", briefingFields["When"])
            assertEquals(schedule.timeZone, briefingFields["Time zone"])
            val replyFields = requireNotNull(reviewedCall(stopReply, verified)).fields.toMap()
            assertEquals("Outlook · home", replyFields["Mailbox"])
            assertEquals(reply.expectedEmail, replyFields["Waiting for"])
            assertTrue(replyFields.getValue("Check by").endsWith(reply.dueAt))
            assertFalse(request.copy(approvalRequestId = "new").canReviewSensitiveCalls(verified))
            assertFalse(request.copy(payload = stopBriefing).canReviewSensitiveCalls(verified))
            signedIn = false
            assertFalse(request.canReviewSensitiveCalls(verified))
        }

    @Test
    fun missingWrongOrAmbiguousSchedulesNeverGrantPermission() =
        runTest {
            val request = PendingRunApproval("approval", "Stop", call("briefing"))
            val wrong = briefing.copy(id = "3ebb960e-dde5-45a5-9882-0782d1f02b15")
            for (items in listOf(emptyList(), listOf(wrong), listOf(briefing, briefing))) {
                coEvery { desk.briefings() } returns items
                assertNull(VerifiedDeskSchedules.load(request, desk) { true })
            }
            coVerify(exactly = 0) { desk.followUps() }
        }
}
