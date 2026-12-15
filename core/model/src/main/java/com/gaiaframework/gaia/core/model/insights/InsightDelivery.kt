package com.gaiaframework.gaia.core.model.insights

import java.time.Instant

enum class ReminderTiming(
    val value: String,
) {
    Deadline("deadline"),
    Before15Minutes("before_15m"),
    Before1Hour("before_1h"),
    Morning("morning"),
    Custom("custom"),
    In1Hour("in_1h"),
}

data class InsightReminder(
    val timing: ReminderTiming,
    val remindAt: Instant? = null,
) {
    init {
        require((timing == ReminderTiming.Custom) == (remindAt != null))
    }
}

private val InsightPreferences.allowAlerts get() = enabled && !paused && shadow != true && dailyLimit > 0

fun InsightStatus.allowsInterruption(prefs: InsightPreferences): Boolean {
    if (!available || shadow || serverShadow == true) return false
    if (!prefs.allowAlerts || notificationCeiling == 0) return false
    val until = prefs.focusUntil ?: return true
    // The status was just fetched. The server's clock is authoritative for delivery.
    return runCatching { !Instant.parse(until).isAfter(Instant.parse(serverTime)) }.getOrDefault(false)
}
