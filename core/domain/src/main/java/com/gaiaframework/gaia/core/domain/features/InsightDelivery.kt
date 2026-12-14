package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightResponse
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightStatus
import com.gaiaframework.gaia.core.model.insights.allowsInterruption
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

/** Signal only. Never use replayed event content as evidence or as a reason to deliver an alert. */
val UserEvent.insightAccessChanged: Boolean
    get() {
        if (family != "insight" || type != "insight.changed") return false
        val reason = (payload["reason"] as? JsonPrimitive)?.content
        return reason == "preferences" || reason == "withdrawal"
    }

/** Only a direct, server-bound notification can have a device receipt. Briefings have no single target. */
data class InsightAlert(
    val item: Insight? = null,
)

suspend fun InsightRepository.currentAlert(
    target: String,
    notificationId: String,
    push: Boolean,
): InsightAlert? {
    val status = status()
    if (!status.canNotify) return null
    val prefs = preferences()
    val channel = if (push) prefs.push else prefs.toast
    if (!channel || !status.allowsInterruption(prefs)) return null
    val now = runCatching { Instant.parse(status.serverTime) }.getOrNull() ?: return null
    return authorizedAlert(target, notificationId, status, prefs, now)
}

private suspend fun InsightRepository.authorizedAlert(
    target: String,
    notificationId: String,
    status: InsightStatus,
    prefs: InsightPreferences,
    now: Instant,
): InsightAlert? {
    if (target == "insights") {
        val briefing = list(InsightScope(), InsightFeed.Briefing, null)
        return InsightAlert().takeIf { briefing.items.any { it.personalUnread(now) } }
    }
    if (!target.matches(Regex("insights/[A-Za-z0-9_-]{1,160}"))) return null
    val item = detail(target.substringAfter('/'))
    if (!status.reliabilityEnabled) return InsightAlert().takeIf { item.personalUnread(now) }
    return item.alert(notificationId, status, prefs, now)
}

internal fun Insight.alert(
    notificationId: String,
    status: InsightStatus,
    prefs: InsightPreferences,
    now: Instant,
): InsightAlert? {
    if (!activeAt(now) || !allowsAlertScope(status, prefs)) return null
    val receipt = delivery ?: return null
    // Reading a commitment early must not block a new deadline alert. Only the latest episode is valid.
    if (receipt.acknowledged || receipt.notificationId != notificationId) return null
    return InsightAlert(this)
}

fun Insight.allowsAlertScope(
    status: InsightStatus,
    prefs: InsightPreferences,
): Boolean {
    if (assistantId != null) return false
    return projectId?.let { prefs.allowsProjectAlert(it, status) } ?: true
}

fun InsightPreferences.allowsProjectAlert(
    project: String,
    status: InsightStatus,
): Boolean = status.reliabilityEnabled && "project:$project" in sources && reliability?.alertProjects?.contains(project) == true

private fun Insight.personalUnread(now: Instant) = projectId == null && assistantId == null && !read && activeAt(now)

private fun Insight.activeAt(now: Instant) = state == "active" && runCatching { Instant.parse(expiresAt).isAfter(now) }.getOrDefault(false)

suspend fun InsightRepository.recordReceipt(alert: InsightAlert) {
    val item = alert.item ?: return
    val id = item.delivery?.notificationId ?: return
    try {
        respond(item, InsightResponse.Received, id)
    } catch (_: InsightFailure) {
        // A stale or offline receipt must never block the alert or retry against a newer episode.
    }
}
