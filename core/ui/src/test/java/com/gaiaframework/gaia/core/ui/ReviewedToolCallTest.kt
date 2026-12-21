package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.model.PendingRunApproval
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewedToolCallTest {
    private val digest = "a".repeat(64)

    @Test
    fun mailTrackingRequiresTheSameCompleteArgumentsForDisplayAndApproval() {
        val account = """"provider":"google","providerAccountId":"personal","timeZone":"America/New_York""""
        val reply = """{$account,"messageId":"thread","version":"v1","expectedEmail":"name@example.test","dueAt":"2030-04-20T10:15:00Z"}"""
        val schedule = """{$account,"lookbackHours":12,"localTime":"09:30","weekdaysOnly":false}"""
        val stop = """{"type":"followUp","id":"3ebb960e-dde5-45a5-9882-0782d1f02b14"}"""
        val cases =
            listOf(
                call("track_mail_reply", reply) to ("Waiting for" to "name@example.test"),
                call("schedule_mail_briefing", schedule) to ("When" to "Every day"),
                call("cancel_mail_tracking", stop) to ("Action" to "Stop watching for a reply"),
            )
        for ((request, expected) in cases) {
            val args = request.getValue("requestedPayloadPreview")
            val shown = JsonObject(mapOf("value" to args))
            val exact = JsonObject(request + ("displayArguments" to shown))
            val hidden = JsonObject(shown + ("redactions" to JsonArray(listOf(JsonPrimitive("recipient")))))
            val blocked =
                listOf(
                    JsonObject(request + ("displayArguments" to hidden)),
                    JsonObject(exact - "requestedPayloadPreview"),
                    JsonObject(exact + ("approvalCategory" to JsonPrimitive("other"))),
                    JsonObject(request + ("requestedPayloadPreview" to JsonObject(emptyMap()))),
                    JsonObject(exact + ("requestedPayloadPreview" to JsonObject(emptyMap()))),
                )
            assertTrue(PendingRunApproval("r", "Review", exact).canReviewSensitiveCalls())
            assertTrue(expected in requireNotNull(reviewedCall(exact)).fields)
            for (invalid in blocked) {
                assertFalse(PendingRunApproval("r", "Review", invalid).canReviewSensitiveCalls())
                assertFalse(requireNotNull(reviewedCall(invalid)).complete)
            }
        }
    }

    @Test
    fun replyTrackingAcceptsUtcMinutesButRejectsHiddenOrUnreviewableValues() {
        val reply =
            """{
                "provider":"google","providerAccountId":"work","messageId":"thread","version":"v1",
                "expectedEmail":"name@example.test","dueAt":"2030-04-20T10:15Z","timeZone":"America/New_York"
            }"""
        val review = requireNotNull(reviewedCall(call("track_mail_reply", reply)))
        assertTrue(review.complete)
        val deadline = review.fields.toMap().getValue("Check by")
        assertTrue(deadline.endsWith("\n2030-04-20T10:15Z"))
        val blocked =
            listOf(
                reply.replace("thread", ".."),
                reply.replace("v1", "[REDACTED]"),
                reply.replace("work", "work\\u202E"),
                reply.replace("America/New_York", "+03:00"),
                reply.replace("10:15Z", "10:15+01:00"),
                reply.replace("name@example.test", "name@@example.test"),
            )
        for (invalid in blocked) {
            val request = call("track_mail_reply", invalid)
            assertFalse(PendingRunApproval("r", "Review", request).canReviewSensitiveCalls())
        }
    }

    private val email = """{"providerAccountId":"acct","senderAccount":{"email":"from@example.test","providerAccountId":"acct"},
        "digest":"$digest","to":["to@example.test"],"cc":[],"bcc":["private@example.test"],"subject":"Meeting","body":"Agenda",
        "attachments":[{"name":"agenda.pdf","downloadId":"id","sha256":"$digest","size":20,"mimeType":"application/pdf"}]}"""

    @Test fun emailShowsExactRecipientsAndAttachmentAndBlocksRedaction() {
        val call = call("gmail_send", email)
        val review = requireNotNull(reviewedCall(call))
        val fields = review.fields.toMap()
        assertTrue(review.complete)
        assertEquals("private@example.test", fields["Bcc"])
        assertEquals("agenda.pdf (application/pdf, 20 bytes)", fields["Attachments"])
        val redacted = JsonObject(call + ("displayArguments" to Json.parseToJsonElement("""{"redactions":["bcc"]}""")))
        val collapsed = JsonObject(call + ("displayArguments" to Json.parseToJsonElement("""{"collapsed":["body"]}""")))
        assertTrue(requireNotNull(reviewedCall(collapsed)).complete)
        val array = JsonArray(listOf(redacted))
        for (payload in listOf(array, JsonObject(mapOf("gatedToolCalls" to array)))) {
            assertFalse(PendingRunApproval("request", "Send email", payload).canReviewSensitiveCalls())
        }
    }

    @Test fun calendarShowsProposedDatesAndRejectsMismatchedOperation() {
        val preview = """{"digest":"$digest","provider":"google","operation":"create","sendUpdates":"all","accountEmail":"a@example.test",
            "calendarName":"Work","calendarId":"work","providerAccountId":"acct","changes":{"summary":"Review",
            "start":{"date":"2026-12-01"},"end":{"date":"2026-12-02"}}}"""
        val review = requireNotNull(reviewedCall(call("google_calendar_create", preview)))
        assertTrue(review.complete)
        assertTrue(review.fields.any { it.second == "2026-12-02 (exclusive end)" })
        assertFalse(requireNotNull(reviewedCall(call("google_calendar_cancel", preview))).complete)
    }

    @Test fun approvalRequiresAnUnambiguousListOfToolCalls() {
        val valid = call("gmail_send", email)

        fun accepted(vararg entries: JsonObject) = PendingRunApproval("r", "Send", JsonArray(entries.toList())).canReviewSensitiveCalls()
        assertTrue(accepted(valid))
        assertFalse(accepted())
        assertFalse(accepted(valid, valid))
        assertFalse(accepted(JsonObject(valid - "toolName")))
        assertFalse(accepted(JsonObject(valid + ("providerCallId" to JsonPrimitive(" ")))))
        assertFalse(PendingRunApproval("r", "Send", null).canReviewSensitiveCalls())
        assertFalse(accepted(call("gmail_send", email.replace("20,", "\"20\","))))
    }

    @Test fun singleCallArraysAndEnvelopesHaveIdenticalValidation() {
        val valid = call("gmail_send", email)
        val array = JsonArray(listOf(valid))
        for (payload in listOf(valid, array, JsonObject(mapOf("gatedToolCalls" to array)))) {
            assertTrue(PendingRunApproval("r", "Send", payload).canReviewSensitiveCalls())
        }
        val ambiguous = JsonObject(valid + ("gatedToolCalls" to array))
        for (payload in listOf(ambiguous, JsonArray(listOf(ambiguous)), JsonObject(mapOf("gatedToolCalls" to JsonPrimitive("invalid"))))) {
            assertFalse(PendingRunApproval("r", "Send", payload).canReviewSensitiveCalls())
        }
    }

    @Test fun genericApprovalNeedsANonblankSummaryForEveryCall() {
        fun reminder(
            id: String,
            summary: String,
        ) = JsonObject(
            mapOf(
                "toolName" to JsonPrimitive("remind"),
                "providerCallId" to JsonPrimitive(id),
                "summary" to JsonPrimitive(summary),
            ),
        )

        val first = reminder("one", "Remind the team")

        fun accepted(summary: String) =
            PendingRunApproval("id", "Review reminders", JsonArray(listOf(first, reminder("two", summary)))).canReviewSensitiveCalls()
        assertFalse(accepted(""))
        assertFalse(accepted("  \t\n"))
        assertTrue(accepted("Remind the on-call engineer"))
    }

    @Test fun calendarRangesAndReminderValuesMustBeReviewable() {
        val preview = """{"digest":"$digest","provider":"microsoft","operation":"create","sendUpdates":"all","accountEmail":"a@example.test",
            "calendarName":"Work","calendarId":"work","providerAccountId":"acct","changes":{"summary":"Review",
            "start":{"dateTime":"2026-04-08T13:00:00Z","timeZone":"UTC"},"end":{"dateTime":"2026-04-08T14:00:00Z","timeZone":"UTC"},
            "isReminderOn":true,"reminderMinutesBeforeStart":15}}"""

        fun complete(candidate: String) = requireNotNull(reviewedCall(call("outlook_calendar_create", candidate))).complete
        assertTrue(complete(preview))
        assertFalse(complete(preview.replace("14:00", "12:00")))
        assertFalse(complete(preview.replace("2026-04-08", "2026-02-30")))
        assertFalse(complete(preview.replace(",\"timeZone\":\"UTC\"", "")))
        assertFalse(complete(preview.replace("15}", "-1}")))
        assertFalse(complete(preview.replace("isReminderOn", "unexpected")))
    }

    @Test fun calendarCancellationDistinguishesAnOccurrenceFromItsSeries() {
        val preview = """{"digest":"$digest","provider":"google","operation":"cancel","sendUpdates":"all","accountEmail":"a@example.test",
            "calendarName":"Work","calendarId":"cal","providerAccountId":"acct","eventId":"event","expectedVersion":"1",
            "before":{"id":"event","version":"1","calendarId":"cal","title":"Planning","recurringEventId":"parent",
            "start":{"date":"2026-04-08"},"end":{"date":"2026-04-09"},"attendees":[{"email":"b@example.test"}],
            "organizer":{"self":true}},"occurrenceScope":"occurrence","changes":{}}"""

        fun complete(candidate: String) = requireNotNull(reviewedCall(call("google_calendar_cancel", candidate))).complete
        assertTrue(complete(preview))
        assertFalse(complete(preview.replace("occurrenceScope\":\"occurrence", "occurrenceScope\":\"series")))
        assertFalse(complete(preview.replace("true", "false")))
        assertFalse(complete(preview.replace("b@example.test", "")))
    }

    private fun call(
        name: String,
        preview: String,
    ): JsonObject =
        JsonObject(
            mapOf(
                "toolName" to JsonPrimitive(name),
                "providerCallId" to JsonPrimitive("call-id"),
                "summary" to JsonPrimitive("Review"),
                "requestedPayloadPreview" to Json.parseToJsonElement(preview).jsonObject,
            ),
        )
}
