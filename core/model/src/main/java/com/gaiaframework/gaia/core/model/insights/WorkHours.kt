package com.gaiaframework.gaia.core.model.insights

/** ISO weekday of the start. An earlier end belongs to the following day. */
data class WorkHours(
    val day: Int,
    val start: String = "09:00",
    val end: String = "17:00",
) {
    val overnight get() = end < start

    companion object {
        val weekdays = (1..5).map { WorkHours(it) }
    }
}

private val clock = Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")

enum class ScheduleError { Days, Time, Equal, Overlap }

fun List<WorkHours>.scheduleError(): ScheduleError? {
    val byDay = associateBy { it.day }
    return when {
        isEmpty() || byDay.size != size || byDay.keys.any { it !in 1..7 } -> ScheduleError.Days
        any { !clock.matches(it.start) || !clock.matches(it.end) } -> ScheduleError.Time
        any { it.start == it.end } -> ScheduleError.Equal
        any { it.overlaps(byDay[it.day % 7 + 1]) } -> ScheduleError.Overlap
        else -> null
    }
}

private fun WorkHours.overlaps(next: WorkHours?) = overnight && next != null && end > next.start
