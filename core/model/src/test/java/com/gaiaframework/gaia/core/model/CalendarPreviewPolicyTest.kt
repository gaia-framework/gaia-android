package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CalendarPreviewPolicyTest {
    @Test fun `calendar date parsers reject normalized impossible dates and retain valid leap days`() {
        for (provider in listOf("google", "microsoft")) {
            val preview = fixture(provider, "create")
            for (date in listOf("2026-02-30", "2025-02-29", "2026-04-31", "2026-13-01", "2026-01-00")) {
                val allDay = json("""{"summary":"Synthetic","start":{"date":"$date"},"end":{"date":"2028-03-01"}}""")
                assertInvalid(provider, "create", withChanges(preview, allDay))
                val timed =
                    json(
                        """{"summary":"Synthetic","start":{"dateTime":"${date}T09:00:00Z","timeZone":"UTC"},
                    "end":{"dateTime":"2028-03-01T10:00:00Z","timeZone":"UTC"}}""",
                    )
                assertInvalid(provider, "create", withChanges(preview, timed))
            }
            for (time in listOf("24:00:00", "23:60:00", "23:59:60")) {
                val invalid =
                    json(
                        """{"summary":"Synthetic","start":{"dateTime":"2028-02-29T${time}Z","timeZone":"UTC"},
                    "end":{"dateTime":"2028-03-01T10:00:00Z","timeZone":"UTC"}}""",
                    )
                assertInvalid(provider, "create", withChanges(preview, invalid))
            }
            val leapDay = json("""{"summary":"Synthetic","start":{"date":"2028-02-29"},"end":{"date":"2028-03-01"}}""")
            assertValid(provider, "create", withChanges(preview, leapDay))
            val leapTime =
                json(
                    """{"summary":"Synthetic","start":{"dateTime":"2028-02-29T09:00:00Z","timeZone":"UTC"},
                "end":{"dateTime":"2028-02-29T10:00:00Z","timeZone":"UTC"}}""",
                )
            assertValid(provider, "create", withChanges(preview, leapTime))
        }
    }

    private val cases =
        listOf("google", "microsoft").flatMap { provider ->
            listOf("create", "update", "cancel", "respond").map { provider to it }
        }

    @Test fun `all operations require frozen identity digest notification policy and operation specific changes`() {
        for ((provider, operation) in cases) {
            val preview = fixture(provider, operation)
            assertValid(provider, operation, preview)
            for (key in listOf("providerAccountId", "accountEmail", "calendarId", "calendarName", "digest", "sendUpdates", "changes")) {
                assertInvalid(provider, operation, JsonObject(preview - key))
                for (bad in listOf(JsonNull, JsonPrimitive(true), JsonPrimitive(42), JsonPrimitive(""), JsonArray(emptyList()))) {
                    assertInvalid(provider, operation, JsonObject(preview + (key to bad)))
                }
            }
            for (digest in listOf("frozen", "a".repeat(63), "A".repeat(64), "g".repeat(64))) {
                assertInvalid(provider, operation, JsonObject(preview + ("digest" to JsonPrimitive(digest))))
            }
            for (policy in listOf("all", "none", "externalOnly")) {
                val changed = JsonObject(preview + ("sendUpdates" to JsonPrimitive(policy)))
                if (provider == "microsoft" && policy == "externalOnly") {
                    assertInvalid(provider, operation, changed)
                } else {
                    assertValid(provider, operation, changed)
                }
            }
        }
    }

    @Test fun `existing operations require matching complete originals without truncation`() {
        for (provider in listOf("google", "microsoft")) {
            for (operation in listOf("update", "cancel", "respond")) {
                val preview = fixture(provider, operation)
                val before = preview["before"] as JsonObject
                for (key in listOf("eventId", "expectedVersion")) {
                    assertInvalid(provider, operation, JsonObject(preview - key))
                    assertInvalid(provider, operation, JsonObject(preview + (key to JsonPrimitive("other"))))
                }
                for (key in listOf("id", "calendarId", "version", "title", "start", "end", "attendees")) {
                    assertInvalid(provider, operation, withBefore(preview, JsonObject(before - key)))
                    assertInvalid(provider, operation, withBefore(preview, JsonObject(before + (key to JsonNull))))
                }
                for (marker in listOf(JsonNull, JsonPrimitive("title"), json("""["title"]"""))) {
                    assertInvalid(provider, operation, withBefore(preview, JsonObject(before + ("truncatedFields" to marker))))
                }
                assertValid(provider, operation, withBefore(preview, JsonObject(before + ("title" to JsonPrimitive("")))))
                assertValid(provider, operation, withBefore(preview, JsonObject(before + ("truncatedFields" to JsonArray(emptyList())))))
            }
        }
    }

    @Test fun `create requires summary range and no existing identity or scope`() {
        for (provider in listOf("google", "microsoft")) {
            val preview = fixture(provider, "create")
            val changes = preview["changes"] as JsonObject
            for (key in listOf("summary", "start", "end")) {
                assertInvalid(provider, "create", withChanges(preview, JsonObject(changes - key)))
            }
            for (key in listOf("before", "eventId", "expectedVersion", "occurrenceScope")) {
                assertInvalid(provider, "create", JsonObject(preview + (key to JsonNull)))
            }
        }
    }

    @Test fun `updates require nonempty allowed changes with correct field types and complete merged range`() {
        for (provider in listOf("google", "microsoft")) {
            val preview = fixture(provider, "update")
            val badChanges =
                listOf(
                    "{}",
                    """{"unknown":true}""",
                    """{"summary":false}""",
                    """{"summary":""}""",
                    """{"description":null}""",
                    """{"location":42}""",
                    """{"recurrence":[]}""",
                    """{"recurrence":["daily"]}""",
                    """{"recurrence":["RRULE:FREQ=DAILY","RRULE:FREQ=WEEKLY"]}""",
                    """{"attendees":["guest@example.test"]}""",
                    """{"attendees":[{"email":true}]}""",
                    """{"end":{"dateTime":"2026-11-01T08:00:00-05:00","timeZone":"America/New_York"}}""",
                    """{"start":{"date":"2026-11-01"}}""",
                )
            badChanges.forEach { assertInvalid(provider, "update", withChanges(preview, json(it))) }
            val goodChanges =
                listOf(
                    """{"description":""}""",
                    """{"location":""}""",
                    """{"attendees":[]}""",
                    """{"recurrence":["RRULE:FREQ=DAILY"]}""",
                    """{"summary":"Updated"}""",
                )
            goodChanges.forEach { assertValid(provider, "update", withChanges(preview, json(it))) }
            val tooMany = JsonArray(List(101) { json("""{"email":"guest@example.test"}""") })
            assertInvalid(provider, "update", withChanges(preview, JsonObject(mapOf("attendees" to tooMany))))
        }
    }

    @Test fun `timed changes require offsets zones and valid increasing instants and all day ends are exclusive`() {
        for (provider in listOf("google", "microsoft")) {
            val preview = fixture(provider, "create")
            val changes = preview["changes"] as JsonObject
            val invalidTimes =
                listOf(
                    "{}",
                    "null",
                    """{"date":"2026-02-30"}""",
                    """{"date":"2026-11-01","dateTime":"2026-11-01T09:00:00Z"}""",
                    """{"dateTime":"2026-11-01T09:00:00" ,"timeZone":"UTC"}""",
                    """{"dateTime":"2026-11-01T09:00:00Z"}""",
                    """{"dateTime":"invalid","timeZone":"UTC"}""",
                    """{"dateTime":"2026-11-01T09:00:00Z","timeZone":true}""",
                )
            invalidTimes.forEach { assertInvalid(provider, "create", withChanges(preview, JsonObject(changes + ("start" to json(it))))) }
            val allDay =
                JsonObject(
                    changes +
                        mapOf(
                            "start" to json("""{"date":"2026-11-01"}"""),
                            "end" to json("""{"date":"2026-11-02"}"""),
                        ),
                )
            assertValid(provider, "create", withChanges(preview, allDay))
            val review = calendarApprovalReview("${provider}_calendar_create", withChanges(preview, allDay))
            org.junit.Assert.assertTrue(review?.text.orEmpty().contains("exclusive all-day end"))
            assertInvalid(provider, "create", withChanges(preview, JsonObject(allDay + ("end" to allDay.getValue("start")))))
        }
    }

    @Test fun `cancel accepts only empty changes and explicit organizer for meetings while respond has exactly one response`() {
        for (provider in listOf("google", "microsoft")) {
            val cancel = fixture(provider, "cancel")
            assertInvalid(provider, "cancel", withChanges(cancel, json("""{"summary":"Hidden change"}""")))
            val before = cancel["before"] as JsonObject
            val meeting = JsonObject(before + ("attendees" to json("""[{"email":"guest@example.test"}]""")))
            for (organizer in listOf(JsonNull, json("{}"), json("""{"self":false}"""), json("""{"self":"true"}"""))) {
                assertInvalid(provider, "cancel", withBefore(cancel, JsonObject(meeting + ("organizer" to organizer))))
            }
            assertInvalid(provider, "cancel", withBefore(cancel, JsonObject(meeting - "organizer")))
            assertValid(provider, "cancel", withBefore(cancel, JsonObject(meeting + ("organizer" to json("""{"self":true}""")))))
            val respond = fixture(provider, "respond")
            for (response in listOf("accepted", "declined", "tentative")) {
                assertValid(provider, "respond", withChanges(respond, json("""{"responseStatus":"$response"}""")))
            }
            for (bad in listOf(
                "{}",
                """{"responseStatus":"none"}""",
                """{"responseStatus":true}""",
                """{"responseStatus":"accepted","summary":"Hidden change"}""",
            )) {
                assertInvalid(provider, "respond", withChanges(respond, json(bad)))
            }
        }
    }

    @Test fun `reminders use correct provider types bounds and create dependencies`() {
        val google = fixture("google", "create")
        val microsoft = fixture("microsoft", "create")
        val googleBad =
            listOf(
                """{"reminders":null}""",
                """{"reminders":{"useDefault":"true"}}""",
                """{"reminders":{"useDefault":true,"overrides":[]}}""",
                """{"reminders":{"useDefault":false}}""",
                """{"reminders":{"useDefault":false,"overrides":[{"method":"sms","minutes":10}]}}""",
                """{"reminders":{"useDefault":false,"overrides":[{"method":"popup","minutes":"10"}]}}""",
                """{"reminders":{"useDefault":false,"overrides":[{"method":"popup","minutes":40321}]}}""",
                """{"isReminderOn":false}""",
            )
        googleBad.forEach { assertInvalid("google", "create", addChanges(google, it)) }
        val microsoftBad =
            listOf(
                """{"isReminderOn":"true"}""",
                """{"isReminderOn":true}""",
                """{"reminderMinutesBeforeStart":-1}""",
                """{"reminderMinutesBeforeStart":1.5}""",
                """{"reminderMinutesBeforeStart":"15"}""",
                """{"reminders":{"useDefault":true}}""",
            )
        microsoftBad.forEach { assertInvalid("microsoft", "create", addChanges(microsoft, it)) }
        assertValid("google", "create", addChanges(google, """{"reminders":{"useDefault":true}}"""))
        assertValid("google", "create", addChanges(google, """{"reminders":{"useDefault":false,"overrides":[]}}"""))
        assertValid("microsoft", "create", addChanges(microsoft, """{"isReminderOn":true,"reminderMinutesBeforeStart":0}"""))
        assertValid("microsoft", "update", addChanges(fixture("microsoft", "update"), """{"isReminderOn":true}"""))
    }

    private fun fixture(
        provider: String,
        operation: String,
    ): JsonObject {
        val base =
            json(
                """{"provider":"$provider","operation":"$operation","providerAccountId":"account","accountEmail":"owner@example.test",
            "calendarId":"calendar","calendarName":"Team","digest":"${"a".repeat(64)}","sendUpdates":"all",
            "eventId":"event","expectedVersion":"version","before":{"id":"event","calendarId":"calendar","version":"version",
            "title":"Original","start":{"dateTime":"2026-11-01T09:00:00-05:00","timeZone":"America/New_York"},
            "end":{"dateTime":"2026-11-01T10:00:00-05:00","timeZone":"America/New_York"},"attendees":[]},
            "changes":{"summary":"Synthetic","start":{"dateTime":"2026-11-01T09:00:00-05:00","timeZone":"America/New_York"},
            "end":{"dateTime":"2026-11-01T10:00:00-05:00","timeZone":"America/New_York"}}}""",
            ) as JsonObject
        return when (operation) {
            "create" -> JsonObject(base - "eventId" - "expectedVersion" - "before")
            "cancel" -> withChanges(base, json("{}"))
            "respond" -> withChanges(base, json("""{"responseStatus":"accepted"}"""))
            else -> base
        }
    }

    private fun addChanges(
        preview: JsonObject,
        changes: String,
    ): JsonObject = withChanges(preview, JsonObject((preview["changes"] as JsonObject) + (json(changes) as JsonObject)))

    private fun withChanges(
        preview: JsonObject,
        changes: JsonElement,
    ): JsonObject = JsonObject(preview + ("changes" to changes))

    private fun withBefore(
        preview: JsonObject,
        before: JsonObject,
    ): JsonObject = JsonObject(preview + ("before" to before))

    private fun json(value: String): JsonElement = Json.parseToJsonElement(value)

    private fun assertValid(
        provider: String,
        operation: String,
        preview: JsonObject,
    ) {
        assertNull("$provider $operation complete preview", calendarApprovalReview("${provider}_calendar_$operation", preview)?.error)
    }

    private fun assertInvalid(
        provider: String,
        operation: String,
        preview: JsonObject,
    ) {
        assertNotNull("$provider $operation incomplete preview", calendarApprovalReview("${provider}_calendar_$operation", preview)?.error)
    }
}
