package com.gaiaframework.gaia.core.model.desk

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant

sealed interface DeskTrackingApproval {
    data class Reply(
        val request: NewDeskFollowUp,
    ) : DeskTrackingApproval

    data class Briefing(
        val schedule: DeskBriefingSchedule,
    ) : DeskTrackingApproval

    data class Cancel(
        val id: String,
        val briefing: Boolean,
    ) : DeskTrackingApproval

    data object Incomplete : DeskTrackingApproval
}

private val trackingTools = setOf("track_mail_reply", "schedule_mail_briefing", "cancel_mail_tracking")

/** The voice and chat decision paths must agree on the complete action the caller can review. */
fun JsonObject.deskTrackingApproval(): DeskTrackingApproval? {
    val name = (get("toolName") as? JsonPrimitive)?.content
    if (name !in trackingTools) return null
    val preview = trackingArguments() ?: return DeskTrackingApproval.Incomplete
    return try {
        when (name) {
            "track_mail_reply" -> DeskTrackingApproval.Reply(preview.reply())
            "schedule_mail_briefing" -> DeskTrackingApproval.Briefing(preview.briefing())
            else -> preview.cancellation()
        }
    } catch (_: IllegalArgumentException) {
        DeskTrackingApproval.Incomplete
    }
}

private fun JsonObject.trackingArguments(): JsonObject? {
    val preview = get("requestedPayloadPreview")
    val display = get("displayArguments") ?: return preview as? JsonObject
    if (display !is JsonObject || display.hasHiddenFields()) return null
    val shown = display["value"] as? JsonObject ?: return null
    return shown.takeIf { preview == null || preview == it }
}

private fun JsonObject.hasHiddenFields() =
    listOf("redactions", "collapsed").any { field -> get(field)?.let { it !is JsonArray || it.isNotEmpty() } == true }

private fun JsonObject.field(name: String): String {
    val value = requireNotNull(get(name) as? JsonPrimitive)
    require(value.isString && value.content.isNotBlank() && value.content == value.content.trim())
    return value.content
}

private fun JsonObject.reply(): NewDeskFollowUp {
    require(keys == setOf("provider", "providerAccountId", "messageId", "version", "expectedEmail", "dueAt", "timeZone"))
    val request =
        NewDeskFollowUp(
            field("provider"),
            field("providerAccountId"),
            field("messageId"),
            field("version"),
            field("expectedEmail"),
            field("dueAt"),
            field("timeZone"),
        )
    require(request.provider == "google" || request.provider == "microsoft")
    require('@' in request.expectedEmail && runCatching { Instant.parse(request.dueAt) }.isSuccess)
    return request
}

private fun JsonObject.briefing(): DeskBriefingSchedule {
    require(keys == setOf("provider", "providerAccountId", "localTime", "timeZone", "lookbackHours", "weekdaysOnly"))
    val hours = requireNotNull(get("lookbackHours") as? JsonPrimitive)
    val weekdays = requireNotNull(get("weekdaysOnly") as? JsonPrimitive)
    require(!hours.isString && !weekdays.isString)
    return DeskBriefingSchedule(
        field("provider"),
        field("providerAccountId"),
        field("timeZone"),
        field("localTime"),
        requireNotNull(hours.intOrNull),
        requireNotNull(weekdays.booleanOrNull),
    )
}

private fun JsonObject.cancellation(): DeskTrackingApproval.Cancel {
    require(keys == setOf("type", "id"))
    val type = field("type")
    val id = field("id")
    require(type in setOf("followUp", "briefing") && isDeskId(id))
    return DeskTrackingApproval.Cancel(id, type == "briefing")
}
