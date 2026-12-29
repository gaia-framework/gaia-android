package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.domain.features.VerifiedDeskSchedules
import com.gaiaframework.gaia.core.model.desk.DeskBriefingSchedule
import com.gaiaframework.gaia.core.model.desk.DeskTrackingApproval
import com.gaiaframework.gaia.core.model.desk.mailDeadline
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val TIME_ZONE_LABEL = "Time zone"

internal fun DeskTrackingApproval.review(schedules: VerifiedDeskSchedules?): ReviewedCall =
    when (this) {
        DeskTrackingApproval.Incomplete -> ReviewedCall(false)
        is DeskTrackingApproval.Reply ->
            ReviewedCall(
                true,
                listOf(
                    "Action" to "Watch this thread for a reply. No email will be sent.",
                    "Mailbox" to mailbox(request.provider, request.providerAccountId),
                    "Waiting for" to request.expectedEmail,
                    "Check by" to localDeadline(request.dueAt, request.timeZone),
                    TIME_ZONE_LABEL to request.timeZone,
                    "Original message" to request.messageId,
                    "Version" to request.version,
                ),
            )
        is DeskTrackingApproval.Briefing ->
            ReviewedCall(true, listOf("Action" to "Schedule an unread count for this inbox.") + schedule.fields())
        is DeskTrackingApproval.Cancel -> stopReview(schedules)
    }

private fun DeskBriefingSchedule.fields() =
    listOf(
        "Mailbox" to mailbox(provider, providerAccountId),
        "When" to if (weekdaysOnly) "Weekdays" else "Every day",
        "Local time" to localTime,
        TIME_ZONE_LABEL to timeZone,
        "Messages from" to "The previous $lookbackHours hours",
    )

private fun DeskTrackingApproval.Cancel.stopReview(schedules: VerifiedDeskSchedules?): ReviewedCall {
    val details =
        if (briefing) {
            schedules?.briefings?.get(id)?.fields() ?: return ReviewedCall(false)
        } else {
            val thread = schedules?.followUps?.get(id) ?: return ReviewedCall(false)
            listOf(
                "Mailbox" to mailbox(thread.provider, thread.providerAccountId),
                "Waiting for" to thread.expectedEmail,
                "Check by" to localDeadline(thread.dueAt, thread.timeZone),
                TIME_ZONE_LABEL to thread.timeZone,
                "Original message" to thread.messageId,
            )
        }
    val action = if (briefing) "Stop the inbox briefing" else "Stop watching for a reply"
    return ReviewedCall(true, listOf("Action" to action) + details + ("Tracking ID" to id))
}

private fun mailbox(
    provider: String,
    id: String,
) = if (provider == "google") "Gmail · $id" else "Outlook · $id"

private fun localDeadline(
    dueAt: String,
    timeZone: String,
): String =
    runCatching {
        val due = requireNotNull(mailDeadline(dueAt)).atZone(ZoneId.of(timeZone))
        val formatted = due.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM))
        "$formatted\n$dueAt"
    }.getOrDefault(dueAt)
