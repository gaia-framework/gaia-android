package com.gaiaframework.gaia.core.notifications

import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.domain.features.InsightAlert
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.allowsProjectAlert
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.model.activity.ActivityItem
import com.gaiaframework.gaia.core.model.activity.AssignmentAlerts
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.allowsInterruption
import java.time.Instant

/** FCM is a wakeup. Validate the unread inbox row, owner access and current destination preferences before display. */
internal suspend fun InsightRepository.currentAssignmentAlert(
    activities: ActivityRepository,
    row: NotificationItem,
    assignmentId: String,
): InsightAlert? {
    val status = status()
    val settings = preferences()
    if (!status.canNotify || !settings.push || !status.allowsInterruption(settings)) return null
    val item = activities.assignment(assignmentId).item
    if (item.assistantId != null || item.projectId?.let { settings.allowsProjectAlert(it, status) } == false) return null
    val briefing = activities.briefing(InsightScope(projectId = item.projectId))
    if (!item.allowsAlert(briefing.alerts) || row.beforeCheckpoint(briefing.since)) return null
    // Assignment notifications never receive an Insight episode receipt.
    return InsightAlert()
}

private fun ActivityItem.allowsAlert(alerts: AssignmentAlerts): Boolean {
    if (alerts == AssignmentAlerts.Inbox) return false
    return when (status) {
        "completed" -> needsYou || alerts == AssignmentAlerts.All
        "paused" -> needsYou
        "review", "uncertain", "failed", "waiting" -> true
        else -> false
    }
}

private fun NotificationItem.beforeCheckpoint(since: String?): Boolean {
    if (since == null) return false
    return runCatching { Instant.parse(createdAt).isBefore(Instant.parse(since)) }.getOrDefault(true)
}
