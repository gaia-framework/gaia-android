package com.gaiaframework.gaia.core.model.desk

import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.gatedCallsForReview
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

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
private val messageIdentifier = Regex("[A-Za-z0-9_=+@.~!-]+")
private val emailAddress = Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
private val hiddenCharacters = Regex("[\\p{Cc}\\p{Cf}]")

val PendingRunApproval.scheduleCancellations: List<DeskTrackingApproval.Cancel>
    get() = gatedCallsForReview.mapNotNull { it.deskTrackingApproval() as? DeskTrackingApproval.Cancel }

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
    if (containsKey("approvalCategory") && get("approvalCategory") != JsonPrimitive("automation")) return null
    val preview = get("requestedPayloadPreview") as? JsonObject ?: return null
    return when (val display = get("displayArguments")) {
        null -> preview
        is JsonObject -> preview.takeIf { !display.hasHiddenFields() && display["value"] == it }
        else -> null
    }
}

private fun JsonObject.hasHiddenFields() =
    listOf("redactions", "collapsed").any { field -> get(field)?.let { it !is JsonArray || it.isNotEmpty() } == true }

private fun JsonObject.field(
    name: String,
    limit: Int = 200,
): String {
    val value = requireNotNull(get(name) as? JsonPrimitive)
    require(value.isString && value.content.isNotBlank() && value.content == value.content.trim())
    require(value.content.length <= limit && !hiddenCharacters.containsMatchIn(value.content))
    require(value.content.uppercase() !in setOf("[REDACTED]", "[COLLAPSED]"))
    return value.content
}

private fun JsonObject.zone() = field("timeZone", 80).also { require(InsightTimeZones.resolve(it) != null) }

private fun JsonObject.reply(): NewDeskFollowUp {
    require(keys == setOf("provider", "providerAccountId", "messageId", "version", "expectedEmail", "dueAt", "timeZone"))
    val request =
        NewDeskFollowUp(
            field("provider"),
            field("providerAccountId"),
            field("messageId", 512),
            field("version", 1024),
            field("expectedEmail", 254),
            field("dueAt"),
            zone(),
        )
    require(request.provider == "google" || request.provider == "microsoft")
    require(request.messageId !in setOf(".", "..") && messageIdentifier.matches(request.messageId))
    require(emailAddress.matches(request.expectedEmail) && mailDeadline(request.dueAt) != null)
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
        zone(),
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
