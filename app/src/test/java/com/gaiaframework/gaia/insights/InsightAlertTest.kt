package com.gaiaframework.gaia.insights

import com.gaiaframework.gaia.core.domain.features.insightAccessChanged
import com.gaiaframework.gaia.core.model.UserEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InsightAlertTest {
    @Test fun evenReplayedWithdrawalsStopPrivateDeliveryWithoutCreatingAlerts() {
        listOf("withdrawal", "preferences", "items", "review").forEach { reason ->
            val payload = Json.parseToJsonElement("""{"reason":"$reason"}""").jsonObject
            val event = UserEvent("insight", "insight.changed", 2, payload, replayed = true)
            assertEquals(reason == "withdrawal" || reason == "preferences", event.insightAccessChanged)
            assertNull(event.insightAlert())
        }
    }

    @Test fun onlyLivePrivateAlertsCanOpenOpaqueTargets() {
        val payload =
            Json
                .parseToJsonElement(
                    """{"notification":{"id":"n","type":"insight.available","action":{"type":"open_insight","targetId":"item-1"}}}""",
                ).jsonObject
        val event = UserEvent("notification", "notification.created", 1, payload, replayed = false)
        assertEquals("n" to "insights/item-1", event.insightAlert())
        assertNull(event.copy(replayed = true).insightAlert())
        assertNull(event.copy(type = "notification.read").insightAlert())
        assertNull(event.copy(family = "conversation").insightAlert())
        val bad = Json.parseToJsonElement(payload.toString().replace("item-1", "../other")).jsonObject
        assertEquals("n" to "insights", event.copy(payload = bad).insightAlert())
    }
}
