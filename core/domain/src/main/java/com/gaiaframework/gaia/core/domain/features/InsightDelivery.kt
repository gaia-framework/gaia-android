package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightScope
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

/** Signal only. Never use replayed event content as evidence or as a reason to deliver an alert. */
val UserEvent.insightAccessChanged: Boolean
    get() {
        if (family != "insight" || type != "insight.changed") return false
        val reason = (payload["reason"] as? JsonPrimitive)?.content
        return reason == "preferences" || reason == "withdrawal"
    }

/** Both foreground and background alerts require a current unread item in the personal inbox. */
suspend fun InsightRepository.currentPersonalTarget(target: String): Boolean {
    val items =
        when {
            target == "insights" -> list(InsightScope(), InsightFeed.Briefing, null).items
            target.matches(Regex("insights/[A-Za-z0-9_-]{1,160}")) -> listOf(detail(target.substringAfter('/')))
            else -> return false
        }
    return items.any { it.deliverable() }
}

private fun Insight.deliverable(): Boolean {
    if (projectId != null || assistantId != null) return false
    val current = runCatching { Instant.parse(expiresAt).isAfter(Instant.now()) }.getOrDefault(false)
    return state == "active" && !read && current
}
