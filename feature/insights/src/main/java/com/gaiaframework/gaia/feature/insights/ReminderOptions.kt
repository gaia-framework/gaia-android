package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.model.insights.InsightReminder
import com.gaiaframework.gaia.core.model.insights.ReminderTiming
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal data class ReminderOptions(
    val now: Instant,
    val deadline: Instant?,
    val zone: ZoneId,
    val custom: LocalDateTime,
) {
    val choices =
        buildList {
            if (deadline != null) {
                add(ReminderTiming.Deadline)
                add(ReminderTiming.Before15Minutes)
                add(ReminderTiming.Before1Hour)
                add(ReminderTiming.Morning)
            }
            add(ReminderTiming.In1Hour)
            add(ReminderTiming.Custom)
        }

    fun target(option: ReminderTiming): Instant? =
        when (option) {
            ReminderTiming.Deadline -> deadline
            ReminderTiming.Before15Minutes -> deadline?.minusSeconds(900)
            ReminderTiming.Before1Hour -> deadline?.minusSeconds(3600)
            ReminderTiming.Morning ->
                deadline
                    ?.atZone(zone)
                    ?.toLocalDate()
                    ?.atTime(9, 0)
                    ?.uniqueInstant()
            ReminderTiming.In1Hour -> now.plusSeconds(3600)
            ReminderTiming.Custom -> custom.uniqueInstant()
        }

    private fun LocalDateTime.uniqueInstant() =
        zone.rules
            .getValidOffsets(this)
            .singleOrNull()
            ?.let { toInstant(it) }

    fun request(option: ReminderTiming): InsightReminder? {
        val time = target(option) ?: return null
        if (!time.isAfter(now) || time.isAfter(now.plus(365, ChronoUnit.DAYS))) return null
        if (deadline != null && time.isAfter(deadline)) return null
        return InsightReminder(option, time.takeIf { option == ReminderTiming.Custom })
    }
}

internal fun ReminderTiming.label(): String =
    when (this) {
        ReminderTiming.Deadline -> "At the deadline"
        ReminderTiming.Before15Minutes -> "15 minutes before"
        ReminderTiming.Before1Hour -> "1 hour before"
        ReminderTiming.Morning -> "9:00 AM on the day"
        ReminderTiming.In1Hour -> "In 1 hour"
        ReminderTiming.Custom -> "Custom date and time"
    }
