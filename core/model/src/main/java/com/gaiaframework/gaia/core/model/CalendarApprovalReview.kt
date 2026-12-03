package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class CalendarApprovalReview(
    val text: String,
    val error: String?,
)

private data class CalendarTool(
    val provider: String,
    val operation: String,
)

private const val IDENTITY_ERROR =
    "Calendar preview is missing or does not match this tool's provider, action or identity. " +
        "Reject this request and ask for a new preview."
private const val SCOPE_ERROR =
    "Calendar preview has an unsupported scope. " +
        "Scope must match the original event's recurrence and provider; creation must omit scope. " +
        "Reject this request and ask for a new preview."

private const val TRUNCATED_ERROR = "Calendar preview omits original event fields. Reject this request and ask for a complete preview."
private const val INCOMPLETE_ERROR =
    "The complete frozen calendar preview is missing or invalid. Reject this request and ask for a new preview."
private const val ORGANIZER_ERROR =
    "Only the organizer can cancel a meeting. " +
        "Reject this request and use an invitation response to decline instead."

val PendingRunApproval.calendarReviews: List<CalendarApprovalReview>
    get() =
        gatedCallsForReview.mapNotNull { value ->
            calendarApprovalReview(value.string("toolName").orEmpty(), value["requestedPayloadPreview"])
        }

fun calendarApprovalReview(
    toolName: String,
    preview: JsonElement?,
): CalendarApprovalReview? {
    val tool = calendarTool(toolName) ?: return null
    val value = preview as? JsonObject
    val error = previewError(tool, value)
    return CalendarApprovalReview(reviewText(tool, value, error), error)
}

private fun calendarTool(name: String): CalendarTool? {
    val parts = name.split('_')
    if (parts.size != 3 || parts[1] != "calendar") return null
    if (parts[0] !in setOf("google", "microsoft")) return null
    if (parts[2] !in setOf("create", "update", "cancel", "respond")) return null
    return CalendarTool(parts[0], parts[2])
}

private fun previewError(
    tool: CalendarTool,
    value: JsonObject?,
): String? {
    if (value == null) return IDENTITY_ERROR
    val identityMatches =
        listOf(
            value.string("provider") == tool.provider,
            value.string("operation") == tool.operation,
            !value.string("providerAccountId").isNullOrBlank(),
            !value.string("calendarId").isNullOrBlank(),
        ).all { it }
    if (!identityMatches) return IDENTITY_ERROR
    val organizerBlocked = listOf(tool.operation == "cancel", value.isMeeting, value.lacksOrganizerAuthority).all { it }
    return when {
        value.truncatedBefore -> TRUNCATED_ERROR
        !validScope(tool, value) -> SCOPE_ERROR
        organizerBlocked -> ORGANIZER_ERROR
        !completeCalendarPreview(value, tool.provider, tool.operation) -> INCOMPLETE_ERROR
        else -> null
    }
}

private fun validScope(
    tool: CalendarTool,
    value: JsonObject,
): Boolean {
    val hasScope = value.containsKey("occurrenceScope")
    if (tool.operation == "create") return !hasScope
    val scope = value.string("occurrenceScope")
    if (hasScope && scope !in setOf("occurrence", "series")) return false
    if (scope == "occurrence" && (value["changes"] as? JsonObject)?.containsKey("recurrence") == true) return false
    return validExistingScope(tool.provider, value.before, scope)
}

private fun validExistingScope(
    provider: String,
    before: JsonObject?,
    scope: String?,
): Boolean {
    val original = before?.takeIf(::validRecurrenceMarkers) ?: return false
    val instance = !original.string("recurringEventId").isNullOrEmpty()
    val series = original["recurrence"] is JsonArray
    return when {
        instance && series -> false
        instance -> scope == "occurrence"
        series -> scope == "series"
        provider == "microsoft" -> scope == null
        else -> scope == null || scope == "series"
    }
}

private fun validRecurrenceMarkers(before: JsonObject): Boolean {
    val instance = before["recurringEventId"]
    val recurrence = before["recurrence"]
    val validInstance = instance == null || (instance is JsonPrimitive && instance.isString)
    val validRecurrence = recurrence == null || recurrence is JsonArray
    return validInstance && validRecurrence
}

private fun reviewText(
    tool: CalendarTool,
    value: JsonObject?,
    error: String?,
): String =
    buildString {
        if (error != null) appendLine(error)
        appendLine("Calendar action: ${tool.provider} / ${tool.operation}")
        if (tool.operation == "cancel") appendLine(if (value?.isMeeting == true) "Action: Cancel meeting" else "Action: Delete appointment")
        appendLine("Account: ${value?.string("accountEmail").safe()} (ID: ${value?.string("providerAccountId").safe()})")
        appendLine("Calendar: ${value?.string("calendarName").safe()} (ID: ${value?.string("calendarId").safe()})")
        appendLine("Dates: timed values retain their offset and provider time zone; all-day end dates are exclusive.")
        if (tool.operation == "create") {
            appendLine("Creation: when recurrence is present, this creates a new series; it is not limited to one occurrence.")
        }
        val identityKeys = setOf("accountEmail", "providerAccountId", "calendarName", "calendarId", "provider", "operation")
        value?.filterKeys { it !in identityKeys }?.forEach { (key, field) -> appendCalendarField(key, field) }
    }.trimEnd()

private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun StringBuilder.appendCalendarField(
    path: String,
    value: JsonElement,
) {
    when (value) {
        is JsonObject -> {
            if (value.isEmpty()) {
                appendCalendarScalar(path, value)
            } else {
                value.forEach { (key, field) -> appendCalendarField("$path / $key", field) }
            }
        }
        is JsonArray -> {
            if (value.isEmpty()) {
                appendCalendarScalar(path, value)
            } else {
                value.forEachIndexed { index, field -> appendCalendarField("$path [${index + 1}]", field) }
            }
        }
        else -> appendCalendarScalar(path, value)
    }
}

private fun StringBuilder.appendCalendarScalar(
    path: String,
    value: JsonElement,
) {
    val rendered = (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.safe() ?: value.toString()
    appendLine("${calendarLabel(path).safe()}: $rendered")
}

private fun calendarLabel(path: String): String {
    var label =
        path
            .replace("before / ", "Before / ")
            .replace("changes / ", "After / ")
            .replace("dateTime", "date/time (offset retained)")
            .replace("originalTimeZone", "original provider time zone (descriptive Windows/IANA metadata)")
            .replace("timeZone", "time zone (canonical IANA/UTC)")
            .replace("sendUpdates", "Attendee notifications")
    if (path.endsWith("end / date")) label += " (exclusive all-day end)"
    if (path.endsWith("start / date")) label += " (all-day start)"
    return label
}

private fun String?.safe(): String = orEmpty().replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n")

private val JsonObject.before: JsonObject? get() = get("before") as? JsonObject
private val JsonObject.isMeeting: Boolean get() = (before?.get("attendees") as? JsonArray)?.isNotEmpty() == true
private val JsonObject.truncatedBefore: Boolean
    get() {
        val marker = before?.get("truncatedFields") ?: return false
        return marker !is JsonArray || marker.isNotEmpty()
    }
private val JsonObject.lacksOrganizerAuthority: Boolean
    get() {
        val organizer = before?.get("organizer")
        return (organizer as? JsonObject)?.get("self") != JsonPrimitive(true)
    }
