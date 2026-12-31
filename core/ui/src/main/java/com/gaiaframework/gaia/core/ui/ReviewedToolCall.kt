package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.domain.features.VerifiedDeskSchedules
import com.gaiaframework.gaia.core.domain.features.hasVerifiedSchedules
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.approvalPreviewErrors
import com.gaiaframework.gaia.core.model.desk.deskTrackingApproval
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

internal fun PendingRunApproval.reviewCalls(): JsonArray? =
    when (val value = payload) {
        is JsonArray -> value
        is JsonObject ->
            when {
                value.containsKey("gatedToolCalls") && value.containsKey("toolName") -> null
                value.containsKey("gatedToolCalls") -> value["gatedToolCalls"] as? JsonArray
                else -> JsonArray(listOf(value))
            }
        else -> null
    }

internal fun JsonArray?.hasCompleteToolIdentities(): Boolean {
    if (this.isNullOrEmpty()) return false
    val ids = mutableSetOf<String>()
    return all { element ->
        val call = element as? JsonObject ?: return@all false
        if (call.containsKey("gatedToolCalls")) return@all false
        val id = call.identifier("providerCallId") ?: return@all false
        call.identifier("toolName") != null && !call.text("summary").isNullOrBlank() && ids.add(id)
    }
}

private fun JsonObject.identifier(key: String): String? = text(key)?.takeIf { it.isNotEmpty() && it == it.trim() }

fun PendingRunApproval.canReviewSensitiveCalls(schedules: VerifiedDeskSchedules? = null): Boolean {
    if (approvalPreviewErrors.isNotEmpty() || !hasVerifiedSchedules(schedules)) return false
    val calls = reviewCalls() ?: return false
    return calls.hasCompleteToolIdentities() && calls.all { reviewedCall(it as JsonObject, schedules)?.complete != false }
}

internal data class ReviewedCall(
    val complete: Boolean,
    val fields: List<Pair<String, String>> = emptyList(),
)

private val calendarTool = Regex("(google|outlook|microsoft)_calendar_(create|update|respond|cancel)")
private val digest = Regex("[a-f0-9]{64}")

internal fun reviewedCall(
    call: JsonObject,
    schedules: VerifiedDeskSchedules? = null,
): ReviewedCall? = call.deskTrackingApproval()?.review(schedules) ?: reviewedCodeTask(call) ?: reviewedProviderChange(call)

private fun reviewedProviderChange(call: JsonObject): ReviewedCall? {
    val tool = call.text("toolName").orEmpty()
    val calendar = calendarTool.matchEntire(tool)
    if (calendar == null && tool !in setOf("gmail_send", "outlook_send")) return null
    val preview = call["requestedPayloadPreview"] as? JsonObject ?: return ReviewedCall(false)
    val display = call["displayArguments"] as? JsonObject
    if (display.hasHiddenReviewFields(calendar != null)) return ReviewedCall(false)

    return try {
        require(digest.matches(preview.text("digest").orEmpty()))
        if (calendar == null) emailPreview(preview) else calendarPreview(preview, calendar.groupValues)
    } catch (_: IllegalArgumentException) {
        ReviewedCall(false)
    }
}

private fun JsonObject?.hasHiddenReviewFields(calendar: Boolean): Boolean {
    val fields = if (calendar) listOf("redactions", "collapsed") else listOf("redactions")
    return fields.any { field -> this?.get(field)?.let { it !is JsonArray || it.isNotEmpty() } == true }
}

internal fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun requiredText(
    value: JsonObject,
    key: String,
): String = requireNotNull(value.text(key)?.takeIf(String::isNotBlank))

private fun JsonObject.addresses(key: String): List<String>? {
    val values = this[key] as? JsonArray ?: return null
    return values.map {
        (it as? JsonPrimitive)?.takeIf { address -> address.isString && address.content.isNotBlank() }?.content
            ?: return null
    }
}

private fun emailPreview(value: JsonObject): ReviewedCall {
    val sender = requireNotNull(value["senderAccount"] as? JsonObject)
    val account = requiredText(value, "providerAccountId")
    require(account == sender.text("providerAccountId"))
    val from = requiredText(sender, "email")
    val to = requireNotNull(value.addresses("to"))
    require(to.isNotEmpty())
    val cc = requireNotNull(value.addresses("cc"))
    val bcc = requireNotNull(value.addresses("bcc"))
    val subject = requireNotNull(value.text("subject"))
    val body = requireNotNull(value.text("body"))
    val files = requireNotNull(value["attachments"] as? JsonArray)
    val attachments = files.map { requireNotNull(attachmentLabel(it)) }
    return ReviewedCall(
        true,
        buildList {
            add("From" to from)
            add("To" to to.joinToString())
            if (cc.isNotEmpty()) add("Cc" to cc.joinToString())
            if (bcc.isNotEmpty()) add("Bcc" to bcc.joinToString())
            add("Subject" to subject.ifEmpty { "(No subject)" })
            add("Message" to body.ifEmpty { "(Empty message)" })
            if (attachments.isNotEmpty()) add("Attachments" to attachments.joinToString("\n"))
        },
    )
}

private fun attachmentLabel(value: JsonElement): String? {
    val item = value as? JsonObject ?: return null
    if (listOf("name", "mimeType", "downloadId", "sha256").any { item.text(it).isNullOrBlank() }) return null
    val size =
        (item["size"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it in 0..9_007_199_254_740_991L } ?: return null
    return "${item.text("name")} (${item.text("mimeType")}, $size bytes)"
}

private fun calendarPreview(
    value: JsonObject,
    tool: List<String>,
): ReviewedCall {
    val provider = if (tool[1] == "outlook") "microsoft" else tool[1]
    val operation = tool[2]
    require(value.text("operation") == operation && value.text("provider") == provider)
    listOf("accountEmail", "calendarName", "calendarId", "providerAccountId").forEach { requiredText(value, it) }
    val changes = requireNotNull(value["changes"] as? JsonObject)
    val before = value["before"] as? JsonObject
    validateCalendarChanges(provider, operation, changes, before, value)
    val updates = requiredText(value, "sendUpdates")
    require(updates in setOf("none", "all", "externalOnly"))
    require(updates != "externalOnly" || provider == "google")
    return ReviewedCall(
        true,
        buildList {
            add("Action" to operation.replaceFirstChar(Char::uppercase))
            add("Account" to value.text("accountEmail").orEmpty())
            add("Calendar" to value.text("calendarName").orEmpty())
            add("Notify attendees" to value.text("sendUpdates").orEmpty())
            value.text("occurrenceScope")?.let { add("Applies to" to it) }
            before?.let { addAll(eventFields("Current", it)) }
            addAll(eventFields("Proposed", changes))
        },
    )
}

private fun eventFields(
    section: String,
    event: JsonObject,
): List<Pair<String, String>> =
    event.filterKeys { it !in setOf("id", "calendarId", "version", "truncatedFields") }.map { (key, value) ->
        val label =
            when (key) {
                "summary" -> "Title"
                "responseStatus" -> "RSVP"
                else -> key.replace(Regex("([a-z])([A-Z])"), "$1 $2").replaceFirstChar(Char::uppercase)
            }
        "$section · $label" to eventField(key, value)
    }

private fun eventField(
    key: String,
    value: JsonElement,
): String =
    when {
        value is JsonPrimitive -> value.content.ifEmpty { "(Empty)" }
        value is JsonObject && key in setOf("start", "end") -> eventTime(key, value)
        value is JsonArray && key == "attendees" ->
            value.joinToString { (it as? JsonObject)?.text("email") ?: it.toString() }.ifEmpty { "None" }
        else -> value.toString()
    }

private fun eventTime(
    key: String,
    time: JsonObject,
): String {
    val date = time.text("date")
    if (date != null) return if (key == "end") "$date (exclusive end)" else "$date (all day)"
    return listOfNotNull(time.text("dateTime"), time.text("timeZone")).joinToString(" ")
}
