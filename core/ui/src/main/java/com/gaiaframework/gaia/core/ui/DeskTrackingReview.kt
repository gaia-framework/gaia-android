package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.model.desk.DeskTrackingApproval
import com.gaiaframework.gaia.core.model.desk.NewDeskFollowUp
import com.gaiaframework.gaia.core.model.desk.mailDeadline
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun DeskTrackingApproval.review(): ReviewedCall =
    when (this) {
        DeskTrackingApproval.Incomplete -> ReviewedCall(false)
        is DeskTrackingApproval.Reply ->
            ReviewedCall(
                true,
                listOf(
                    "Action" to "Watch this thread for a reply. No email will be sent.",
                    "Mailbox" to mailbox(request.provider, request.providerAccountId),
                    "Waiting for" to request.expectedEmail,
                    "Check by" to request.localDeadline(),
                    "Time zone" to request.timeZone,
                    "Original message" to request.messageId,
                    "Version" to request.version,
                ),
            )
        is DeskTrackingApproval.Briefing ->
            ReviewedCall(
                true,
                listOf(
                    "Action" to "Schedule an unread count for this inbox.",
                    "Mailbox" to mailbox(schedule.provider, schedule.providerAccountId),
                    "When" to if (schedule.weekdaysOnly) "Weekdays" else "Every day",
                    "Local time" to schedule.localTime,
                    "Time zone" to schedule.timeZone,
                    "Messages from" to "The previous ${schedule.lookbackHours} hours",
                ),
            )
        is DeskTrackingApproval.Cancel ->
            ReviewedCall(
                true,
                listOf(
                    "Action" to if (briefing) "Stop the inbox briefing" else "Stop watching for a reply",
                    "Tracking ID" to id,
                ),
            )
    }

private fun mailbox(
    provider: String,
    id: String,
) = if (provider == "google") "Gmail · $id" else "Outlook · $id"

private fun NewDeskFollowUp.localDeadline(): String =
    runCatching {
        val due = requireNotNull(mailDeadline(dueAt)).atZone(ZoneId.of(timeZone))
        val formatted = due.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM))
        "$formatted\n$dueAt"
    }.getOrDefault(dueAt)
