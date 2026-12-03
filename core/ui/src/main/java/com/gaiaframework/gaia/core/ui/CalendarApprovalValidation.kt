package com.gaiaframework.gaia.core.ui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

private val commonFields = setOf("summary", "description", "location", "start", "end", "attendees", "recurrence")
private val timestamp = Regex("""[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\.[0-9]+)?(?:Z|[+-][0-9]{2}:[0-9]{2})""")

internal fun validateCalendarChanges(
    provider: String,
    operation: String,
    changes: JsonObject,
    before: JsonObject?,
    preview: JsonObject,
) {
    when (operation) {
        "cancel" -> require(changes.isEmpty())
        "respond" ->
            require(
                changes.keys == setOf("responseStatus") && changes.text("responseStatus") in setOf("accepted", "declined", "tentative"),
            )
        else -> validateEditedFields(provider, changes, operation)
    }
    if (operation == "create") {
        require(listOf("before", "expectedVersion", "eventId", "occurrenceScope").none(preview::containsKey))
        requiredText(changes, "summary")
        validateRange(changes)
        return
    }
    val current = requireNotNull(before)
    validateCurrentEvent(current, preview)
    validateScope(current, changes, preview)
    if (operation == "update") validateRange(JsonObject(current + changes))
    if (operation == "cancel" && (current["attendees"] as JsonArray).isNotEmpty()) {
        require((current["organizer"] as? JsonObject)?.get("self").strictBoolean() == true)
    }
}

private fun validateCurrentEvent(
    current: JsonObject,
    preview: JsonObject,
) {
    require(current.text("id") == requiredText(preview, "eventId"))
    require(current.text("version") == requiredText(preview, "expectedVersion"))
    require(current.text("calendarId") == preview.text("calendarId"))
    require(current.text("title") != null)
    current["truncatedFields"]?.let { require(it is JsonArray && it.isEmpty()) }
    validateRange(current)
    validateAttendees(current["attendees"])
}

private fun validateScope(
    current: JsonObject,
    changes: JsonObject,
    preview: JsonObject,
) {
    val scope = preview.text("occurrenceScope")
    if ("occurrenceScope" in preview) require(scope in setOf("occurrence", "series"))
    validateRecurrenceShape(current)
    val instance = !current.text("recurringEventId").isNullOrBlank()
    val series = "recurrence" in current
    when {
        instance -> require(!series && scope == "occurrence" && "recurrence" !in changes)
        series -> require(scope == "series")
        else -> require(scope == null || preview.text("provider") == "google" && scope == "series")
    }
}

private fun validateRecurrenceShape(current: JsonObject) {
    current["recurringEventId"]?.let { require(current.text("recurringEventId") != null) }
    current["recurrence"]?.let { require(it is JsonArray) }
}

private fun validateEditedFields(
    provider: String,
    changes: JsonObject,
    operation: String,
) {
    val reminderFields = if (provider == "google") setOf("reminders") else setOf("isReminderOn", "reminderMinutesBeforeStart")
    require(changes.isNotEmpty() && (commonFields + reminderFields).containsAll(changes.keys))
    if ("summary" in changes) requiredText(changes, "summary")
    listOf("description", "location").filter(changes::containsKey).forEach { require(changes.text(it) != null) }
    listOf("start", "end").filter(changes::containsKey).forEach { calendarTime(changes[it], requireZone = true) }
    changes["attendees"]?.let(::validateAttendees)
    changes["recurrence"]?.let {
        val rule = ((it as? JsonArray)?.singleOrNull() as? JsonPrimitive)?.takeIf { entry -> entry.isString }
        require(rule?.content?.startsWith("RRULE:") == true)
    }
    validateReminders(changes, operation)
}

private fun validateAttendees(value: JsonElement?) {
    val attendees = requireNotNull(value as? JsonArray)
    require(attendees.size <= 100 && attendees.all { !(it as? JsonObject)?.text("email").isNullOrBlank() })
}

private fun JsonElement?.strictBoolean(): Boolean? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull

private fun validMinutes(value: JsonElement?): Boolean =
    (value as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.let { it in 0..40320 } == true

private fun validateReminders(
    changes: JsonObject,
    operation: String,
) {
    changes["reminders"]?.let {
        val reminders = requireNotNull(it as? JsonObject)
        if (requireNotNull(reminders["useDefault"].strictBoolean())) {
            require("overrides" !in reminders)
        } else {
            val overrides = requireNotNull(reminders["overrides"] as? JsonArray)
            require(overrides.size <= 5 && overrides.all(::validOverride))
        }
    }
    val enabled = changes["isReminderOn"].strictBoolean()
    if ("isReminderOn" in changes) require(enabled != null)
    if ("reminderMinutesBeforeStart" in changes || operation == "create" && enabled == true) {
        require(validMinutes(changes["reminderMinutesBeforeStart"]))
    }
}

private fun validOverride(value: JsonElement): Boolean =
    value is JsonObject && value.text("method") in setOf("email", "popup") && validMinutes(value["minutes"])

private fun validateRange(event: JsonObject) {
    val start = calendarTime(event["start"], requireZone = false)
    val end = calendarTime(event["end"], requireZone = false)
    require(start.allDay == end.allDay && start.instant < end.instant)
}

private data class CalendarTime(
    val allDay: Boolean,
    val instant: Instant,
)

private fun calendarTime(
    value: JsonElement?,
    requireZone: Boolean,
): CalendarTime {
    val time = requireNotNull(value as? JsonObject)
    try {
        if ("date" in time) {
            require("dateTime" !in time)
            val date = LocalDate.parse(requiredText(time, "date"))
            require(date.toString() == time.text("date") && date.year in 0..9999)
            return CalendarTime(true, date.atStartOfDay().toInstant(ZoneOffset.UTC))
        }
        val dateTime = requiredText(time, "dateTime")
        require(timestamp.matches(dateTime))
        if (requireZone) requiredText(time, "timeZone")
        return CalendarTime(false, OffsetDateTime.parse(dateTime).toInstant())
    } catch (error: DateTimeException) {
        throw IllegalArgumentException("Invalid calendar time", error)
    }
}
