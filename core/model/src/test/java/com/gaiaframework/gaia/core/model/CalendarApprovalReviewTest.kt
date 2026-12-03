package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarApprovalReviewTest {
    @Test
    fun `existing mutations require an original object with well typed recurrence markers`() {
        val invalid =
            listOf("null", "[]", "\"original\"", "42", "true") +
                listOf("null", "42", "true", "[]", "{}").map { "{\"recurringEventId\":$it}" } +
                listOf("null", "42", "true", "\"RRULE:FREQ=DAILY\"", "{}").map { "{\"recurrence\":$it}" }
        val mutations =
            listOf("google", "microsoft").flatMap { provider ->
                listOf("update", "cancel", "respond").map { provider to it }
            }
        for ((provider, operation) in mutations) {
            val tool = "${provider}_calendar_$operation"
            val preview = JsonObject(fixture(provider, operation) - "occurrenceScope" - "before")
            assertNotNull(calendarApprovalReview(tool, preview)?.error)
            for (before in invalid) {
                assertNotNull(
                    before,
                    calendarApprovalReview(tool, JsonObject(preview + ("before" to Json.parseToJsonElement(before))))?.error,
                )
            }
            val emptyId = JsonObject(original(provider, operation) + ("recurringEventId" to JsonPrimitive("")))
            assertNull(calendarApprovalReview(tool, JsonObject(preview + ("before" to emptyId)))?.error)
        }
    }

    @Test
    fun `ordinary mutations allow only provider supported optional scope`() {
        for (provider in listOf("google", "microsoft")) {
            for (operation in listOf("update", "cancel", "respond")) {
                val single = JsonObject(fixture(provider, operation) - "occurrenceScope" + ("before" to original(provider, operation)))
                val tool = "${provider}_calendar_$operation"
                assertNull(calendarApprovalReview(tool, single)?.error)
                val series = JsonObject(single + ("occurrenceScope" to JsonPrimitive("series")))
                if (provider == "google") {
                    assertNull(calendarApprovalReview(tool, series)?.error)
                } else {
                    assertNotNull(calendarApprovalReview(tool, series)?.error)
                }
                for (scope in listOf(JsonPrimitive("occurrence"), JsonPrimitive("future"), JsonPrimitive(""), JsonNull)) {
                    assertNotNull(calendarApprovalReview(tool, JsonObject(single + ("occurrenceScope" to scope)))?.error)
                }
            }
        }
    }

    @Test
    fun `recurring mutations require matching original markers including empty recurrence arrays`() {
        val instance = JsonObject(mapOf("recurringEventId" to JsonPrimitive("parent-series")))
        val emptySeries = JsonObject(mapOf("recurrence" to JsonArray(emptyList())))
        val series = JsonObject(mapOf("recurrence" to JsonArray(listOf(JsonPrimitive("RRULE:FREQ=DAILY;COUNT=2")))))
        val mutations =
            listOf("google", "microsoft").flatMap { provider ->
                listOf("update", "cancel", "respond").map { provider to it }
            }
        for ((provider, operation) in mutations) {
            val tool = "${provider}_calendar_$operation"
            for ((before, required) in listOf(instance to "occurrence", emptySeries to "series", series to "series")) {
                val original = fixture(provider, operation)
                val changes = JsonObject((original["changes"] as JsonObject) - "recurrence")
                val completeBefore = JsonObject(original(provider, operation) + before)
                val preview = JsonObject(original - "occurrenceScope" + ("before" to completeBefore) + ("changes" to changes))
                assertNotNull(calendarApprovalReview(tool, preview)?.error)
                for (scope in listOf("occurrence", "series", "future")) {
                    val review = calendarApprovalReview(tool, JsonObject(preview + ("occurrenceScope" to JsonPrimitive(scope))))
                    assertEquals(scope != required, review?.error != null)
                }
            }
            val conflictingBefore = JsonObject(original(provider, operation) + instance + emptySeries)
            val conflicting = JsonObject(fixture(provider, operation) + ("before" to conflictingBefore))
            assertNotNull(calendarApprovalReview(tool, JsonObject(conflicting - "occurrenceScope"))?.error)
            for (scope in listOf("occurrence", "series")) {
                assertNotNull(
                    calendarApprovalReview(tool, JsonObject(conflicting + ("occurrenceScope" to JsonPrimitive(scope))))?.error,
                )
            }
        }
    }

    @Test
    fun `new recurrence does not change the scope classification of the original event`() {
        for (provider in listOf("google", "microsoft")) {
            val preview = JsonObject(fixture(provider, "update") - "occurrenceScope" + ("before" to original(provider, "update")))
            assertNull(calendarApprovalReview("${provider}_calendar_update", preview)?.error)
            val create = fixture(provider, "create")
            for (scope in listOf("occurrence", "series")) {
                val scoped = JsonObject(create + ("occurrenceScope" to JsonPrimitive(scope)))
                assertNotNull(calendarApprovalReview("${provider}_calendar_create", scoped)?.error)
            }
        }
    }

    @Test
    fun `an occurrence cannot change recurrence even though a single appointment can become a series`() {
        for (provider in listOf("google", "microsoft")) {
            val before = JsonObject(original(provider, "update") + ("recurringEventId" to JsonPrimitive("parent-series")))
            val preview =
                JsonObject(
                    fixture(provider, "update") + ("before" to before) + ("occurrenceScope" to JsonPrimitive("occurrence")),
                )
            assertNotNull(calendarApprovalReview("${provider}_calendar_update", preview)?.error)
        }
    }

    @Test
    fun `every calendar operation retains readable identity before after recurrence and reminder values`() {
        for (provider in listOf("google", "microsoft")) {
            for (operation in listOf("create", "update", "cancel", "respond")) {
                val preview = fixture(provider, operation)
                val review = checkNotNull(calendarApprovalReview("${provider}_calendar_$operation", preview))
                assertNull(review.error)
                assertReadableReview(provider, operation, review)
                val call =
                    JsonObject(
                        mapOf("toolName" to JsonPrimitive("${provider}_calendar_$operation"), "requestedPayloadPreview" to preview),
                    )
                for (payload in listOf(JsonArray(listOf(call)), JsonObject(mapOf("gatedToolCalls" to JsonArray(listOf(call)))), call)) {
                    assertEquals(listOf(review), PendingRunApproval("id", "Review", payload).calendarReviews)
                }
            }
        }
    }

    @Test
    fun `mismatched provider operation identity create scope and missing preview are blocked`() {
        val preview = fixture("google", "create")
        val invalid =
            listOf("provider", "operation", "providerAccountId", "occurrenceScope").map { key ->
                JsonObject(preview + (key to JsonPrimitive(if (key == "providerAccountId") "" else "microsoft")))
            } + listOf(null)
        invalid.forEach { assertNotNull(calendarApprovalReview("google_calendar_create", it)?.error) }
        assertNull(calendarApprovalReview("gmail_send", null))
    }

    @Test
    fun `recurring mutation requires supported scope and readable strings cannot impersonate metadata`() {
        val preview = fixture("microsoft", "update")
        for (scope in listOf("future", "")) {
            val scoped = JsonObject(preview + ("occurrenceScope" to JsonPrimitive(scope)))
            assertNotNull(calendarApprovalReview("microsoft_calendar_update", scoped)?.error)
        }
        assertNotNull(calendarApprovalReview("microsoft_calendar_update", JsonObject(preview - "occurrenceScope"))?.error)
        val named = JsonObject(preview + ("calendarName" to JsonPrimitive("Team\nCalendar action: google / cancel")))
        val review = checkNotNull(calendarApprovalReview("microsoft_calendar_update", named))
        assertNull(review.error)
        assertTrue(review.text.contains("Team\\nCalendar action:"))
        assertTrue(!review.text.contains("Team\nCalendar action:"))
    }

    @Test
    fun `truncated original fields block approval while preserving the visible marker`() {
        val preview = fixture("google", "update")
        val before = JsonObject(mapOf("truncatedFields" to JsonArray(listOf(JsonPrimitive("description")))))
        val review = checkNotNull(calendarApprovalReview("google_calendar_update", JsonObject(preview + ("before" to before))))
        assertNotNull(review.error)
        assertTrue(review.text.contains("truncatedFields"))
        assertTrue(review.text.contains("description"))
        val complete = JsonObject((preview["before"] as JsonObject) + ("truncatedFields" to JsonArray(emptyList())))
        assertNull(calendarApprovalReview("google_calendar_update", JsonObject(preview + ("before" to complete)))?.error)
    }

    @Test
    fun `meeting cancellation checks explicit organizer and distinguishes appointments`() {
        for (provider in listOf("google", "microsoft")) {
            val preview = fixture(provider, "cancel")
            val before = JsonObject(original(provider, "cancel") + ("organizer" to Json.parseToJsonElement("""{"self":false}""")))
            val review =
                checkNotNull(
                    calendarApprovalReview(
                        "${provider}_calendar_cancel",
                        JsonObject(
                            preview - "occurrenceScope" + ("before" to before),
                        ),
                    ),
                )
            assertNotNull(review.error)
            assertTrue(review.text.contains("Cancel meeting"))
            for (organizer in listOf("""{"self":true}""", "null", "{}", """{"self":"true"}""")) {
                val allowed = JsonObject(original(provider, "cancel") + ("organizer" to Json.parseToJsonElement(organizer)))
                assertEquals(
                    organizer != """{"self":true}""",
                    calendarApprovalReview(
                        "${provider}_calendar_cancel",
                        JsonObject(
                            preview - "occurrenceScope" + ("before" to allowed),
                        ),
                    )?.error != null,
                )
            }
            val missing = JsonObject(original(provider, "cancel") - "organizer")
            assertNotNull(calendarApprovalReview("${provider}_calendar_cancel", JsonObject(preview + ("before" to missing)))?.error)
            val appointment = JsonObject(before + ("attendees" to JsonArray(emptyList())))
            val allowed =
                checkNotNull(
                    calendarApprovalReview(
                        "${provider}_calendar_cancel",
                        JsonObject(
                            preview - "occurrenceScope" + ("before" to appointment),
                        ),
                    ),
                )
            assertNull(allowed.error)
            assertTrue(allowed.text.contains("Delete appointment"))
        }
    }

    @Test
    fun `original provider zone is descriptive and never replaces canonical instants or zones`() {
        val original = fixture("microsoft", "update")
        val before =
            JsonObject(
                (original["before"] as JsonObject) - "recurrence" +
                    mapOf(
                        "recurringEventId" to JsonPrimitive("parent-series"),
                        "start" to
                            Json.parseToJsonElement(
                                """{"dateTime":"2026-11-01T05:30:00Z","timeZone":"UTC","originalTimeZone":"Eastern Standard Time"}""",
                            ),
                    ),
            )
        val changes =
            Json.parseToJsonElement(
                """{"start":{"dateTime":"2026-11-01T01:30:00-05:00","timeZone":"America/New_York",
            "originalTimeZone":"Eastern Standard Time"}}""",
            )
        val payload =
            JsonObject(
                original +
                    mapOf(
                        "before" to before,
                        "changes" to changes,
                        "occurrenceScope" to JsonPrimitive("occurrence"),
                    ),
            )
        val review = checkNotNull(calendarApprovalReview("microsoft_calendar_update", payload))
        assertNull(review.error)
        listOf(
            "2026-11-01T05:30:00Z",
            "2026-11-01T01:30:00-05:00",
            "UTC",
            "America/New_York",
            "Eastern Standard Time",
            "descriptive Windows/IANA metadata",
            "canonical IANA/UTC",
        ).forEach { assertTrue(review.text.contains(it)) }
    }

    private fun fixture(
        provider: String,
        operation: String,
    ): JsonObject {
        val fields =
            (
                Json.parseToJsonElement(
                    """{"provider":"$provider","operation":"$operation","providerAccountId":"stable-account","accountEmail":"owner@example.com",
            "calendarId":"calendar-one","calendarName":"Team","digest":"${"a".repeat(64)}",
            "before":{"id":"event-one","calendarId":"calendar-one","version":"version-one","title":"Original event",
            "start":{"dateTime":"2026-11-01T09:00:00-05:00","timeZone":"America/New_York"},
            "end":{"dateTime":"2026-11-01T10:00:00-05:00","timeZone":"America/New_York"},
            "attendees":[{"email":"guest@example.com"}],"organizer":{"self":true},
            "reminders":{"opaque":"provider-original","isReminderOn":false}},
            "changes":{"summary":"Updated event","start":{"dateTime":"2026-11-01T09:30:00-05:00","timeZone":"America/New_York"},
            "end":{"dateTime":"2026-11-01T10:30:00-05:00","timeZone":"America/New_York"},
            "recurrence":["RRULE:FREQ=DAILY;COUNT=2"]},"sendUpdates":"all"}""",
                ) as JsonObject
            ).toMutableMap()
        if (operation == "create") {
            fields.remove("before")
        } else {
            fields["eventId"] = JsonPrimitive("event-one")
            fields["expectedVersion"] = JsonPrimitive("version-one")
            fields["occurrenceScope"] = JsonPrimitive("series")
            fields["before"] =
                JsonObject(
                    (fields["before"] as JsonObject) + (
                        "recurrence" to JsonArray(listOf(JsonPrimitive("RRULE:FREQ=DAILY;COUNT=2")))
                    ),
                )
        }
        val reminders =
            if (provider == "google") {
                """{"reminders":{"useDefault":false,"overrides":[{"method":"popup","minutes":40320}]}}"""
            } else {
                """{"isReminderOn":true,"reminderMinutesBeforeStart":15}"""
            }
        fields["changes"] =
            when (operation) {
                "cancel" -> JsonObject(emptyMap())
                "respond" -> Json.parseToJsonElement("""{"responseStatus":"accepted"}""")
                else -> JsonObject((fields["changes"] as JsonObject) + (Json.parseToJsonElement(reminders) as JsonObject))
            }
        return JsonObject(fields)
    }

    private fun original(
        provider: String,
        operation: String,
    ): JsonObject = JsonObject((fixture(provider, operation)["before"] as JsonObject) - "recurrence" - "recurringEventId")

    private fun assertReadableReview(
        provider: String,
        operation: String,
        review: CalendarApprovalReview,
    ) {
        listOf("stable-account", "owner@example.com", "calendar-one", "Team", "-05:00", "America/New_York", "Attendee notifications")
            .forEach { assertTrue("Missing $it", review.text.contains(it)) }
        if (operation == "create") assertTrue(review.text.contains("new series"))
        if (operation != "create") {
            listOf("Before", "opaque", "RRULE:FREQ=DAILY;COUNT=2").forEach { assertTrue(review.text.contains(it)) }
        }
        if (operation in listOf("create", "update")) {
            val reminderFields =
                if (provider == "google") {
                    listOf("useDefault", "overrides", "popup", "40320")
                } else {
                    listOf("isReminderOn", "reminderMinutesBeforeStart")
                }
            (reminderFields + "After").forEach { assertTrue("Missing $it", review.text.contains(it)) }
        }
    }
}
