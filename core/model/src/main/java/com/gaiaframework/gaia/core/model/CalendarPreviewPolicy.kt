package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Checks review completeness only; the backend retains frozen-digest and dispatch authority. */
internal fun completeCalendarPreview(
    value: JsonObject,
    provider: String,
    operation: String,
): Boolean {
    val changes = value["changes"] as? JsonObject ?: return false
    if (!completeMetadata(value, provider) || !completeChanges(changes, provider, operation)) return false

    return if (operation == "create") {
        listOf("before", "eventId", "expectedVersion", "occurrenceScope").none(value::containsKey) && completeRange(changes)
    } else {
        completeBefore(value) && (operation != "update" || completeRange(JsonObject((value["before"] as JsonObject) + changes)))
    }
}

private fun completeMetadata(
    value: JsonObject,
    provider: String,
): Boolean {
    val identity = listOf("providerAccountId", "accountEmail", "calendarId", "calendarName").all { value[it].hasText() }
    val digest = value["digest"].text()?.matches(Regex("[a-f0-9]{64}")) == true
    val policies = if (provider == "google") setOf("all", "externalOnly", "none") else setOf("all", "none")
    return identity && digest && value["sendUpdates"].text() in policies
}

private fun completeBefore(value: JsonObject): Boolean {
    val before = value["before"] as? JsonObject ?: return false
    val identity =
        value["eventId"].hasText() &&
            value["expectedVersion"].hasText() &&
            before["id"] == value["eventId"] &&
            before["calendarId"] == value["calendarId"] &&
            before["version"] == value["expectedVersion"]
    return identity && before["title"].text() != null && completeRange(before) && completeAttendees(before["attendees"])
}

private fun completeChanges(
    value: JsonObject,
    provider: String,
    operation: String,
): Boolean {
    if (operation == "cancel") return value.isEmpty()
    if (operation == "respond") return completeResponse(value)

    val common = setOf("summary", "description", "location", "start", "end", "attendees", "recurrence")
    val reminders = if (provider == "google") setOf("reminders") else setOf("isReminderOn", "reminderMinutesBeforeStart")
    val validKeys = value.isNotEmpty() && value.keys.all { it in common + reminders }
    val create = operation != "create" || completeCreateChanges(value)
    return validKeys && create && completeChangeFields(value) && completeReminders(value, operation)
}

private fun completeResponse(value: JsonObject): Boolean =
    value.keys == setOf("responseStatus") &&
        value["responseStatus"].text() in setOf("accepted", "declined", "tentative")

private fun completeCreateChanges(value: JsonObject): Boolean = value["summary"].hasText() && completeRange(value)

private fun completeChangeFields(value: JsonObject): Boolean {
    val checks: Map<String, (JsonElement?) -> Boolean> =
        mapOf(
            "summary" to { it.hasText() },
            "description" to { it.text() != null },
            "location" to { it.text() != null },
            "start" to { parseCalendarTime(it, requireZone = true) != null },
            "end" to { parseCalendarTime(it, requireZone = true) != null },
            "attendees" to ::completeAttendees,
            "recurrence" to ::completeRecurrence,
        )
    return checks.all { (key, valid) -> !value.containsKey(key) || valid(value[key]) }
}

private fun completeRecurrence(value: JsonElement?): Boolean {
    val rules = value as? JsonArray ?: return false
    return rules.size == 1 && rules.single().text()?.startsWith("RRULE:") == true
}

private fun completeReminders(
    value: JsonObject,
    operation: String,
): Boolean {
    if (value.containsKey("reminders")) return completeGoogleReminders(value["reminders"])

    val enabled = value["isReminderOn"]
    val validEnabled = !value.containsKey("isReminderOn") || enabled in setOf(JsonPrimitive(true), JsonPrimitive(false))
    val validMinutes = !value.containsKey("reminderMinutesBeforeStart") || reminderMinutes(value["reminderMinutesBeforeStart"])
    val completeCreate = operation != "create" || enabled != JsonPrimitive(true) || reminderMinutes(value["reminderMinutesBeforeStart"])
    return validEnabled && validMinutes && completeCreate
}

private fun completeGoogleReminders(value: JsonElement?): Boolean {
    val reminders = value as? JsonObject ?: return false
    if (reminders["useDefault"] == JsonPrimitive(true)) return !reminders.containsKey("overrides")
    val overrides = reminders["overrides"] as? JsonArray ?: return false
    return reminders["useDefault"] == JsonPrimitive(false) &&
        overrides.size <= 5 &&
        overrides.all { item ->
            val reminder = item as? JsonObject
            reminder?.get("method").text() in setOf("email", "popup") && reminderMinutes(reminder?.get("minutes"))
        }
}

private fun reminderMinutes(value: JsonElement?): Boolean =
    (value as? JsonPrimitive)?.let { !it.isString && it.intOrNull in 0..40320 } == true

private fun completeAttendees(value: JsonElement?): Boolean =
    (value as? JsonArray)?.let { it.size <= 100 && it.all { item -> (item as? JsonObject)?.get("email").hasText() } } == true

private fun completeRange(value: JsonObject): Boolean {
    val start = parseCalendarTime(value["start"]) ?: return false
    val end = parseCalendarTime(value["end"]) ?: return false
    val startDate = (value["start"] as JsonObject).containsKey("date")
    val endDate = (value["end"] as JsonObject).containsKey("date")
    return startDate == endDate && start < end
}

private fun parseCalendarTime(
    value: JsonElement?,
    requireZone: Boolean = false,
): Instant? {
    val time = value as? JsonObject ?: return null
    val date = time["date"].text()
    val dateTime = time["dateTime"].text()?.takeIf(Regex("(?:Z|[+-]\\d{2}:\\d{2})$")::containsMatchIn)
    return try {
        when {
            time.containsKey("date") -> parseAllDay(time, date)
            dateTime != null && (!requireZone || time["timeZone"].hasText()) -> OffsetDateTime.parse(dateTime).toInstant()
            else -> null
        }
    } catch (_: DateTimeException) {
        null
    }
}

private fun parseAllDay(
    time: JsonObject,
    date: String?,
): Instant? =
    if (date?.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) == true && !time.containsKey("dateTime")) {
        LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.UTC)
    } else {
        null
    }

private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonElement?.hasText(): Boolean = text()?.isNotBlank() == true
