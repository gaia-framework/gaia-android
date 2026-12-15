package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightReminder
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.ReminderTiming
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URI
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Opt in only on a disposable loopback owner with an active timed commitment. No actions are executed. */
class InsightControlsAcceptanceTest {
    @Test fun previewsTimesAndRestoresDelivery() =
        runBlocking {
            val path = System.getenv("GAIA_ANDROID_INSIGHTS_TIMED_FIXTURE").orEmpty()
            assumeTrue(path.isNotBlank())
            val fixture = Json.parseToJsonElement(File(path).readText()).jsonObject
            val endpoint = fixture.getValue("GAIA_INSIGHTS_FIXTURE_API").jsonPrimitive.content
            require(endpoint.matches(Regex("http://127[.]0[.]0[.]1:[0-9]+/api/v1")))
            require(URI(endpoint).port in 1024..65535 && URI(endpoint).port !in setOf(3000, 3001))
            val client = InsightOwnerSession(endpoint, fixture.getValue("GAIA_INSIGHTS_FIXTURE_TOKEN").jsonPrimitive.content).repository
            val status = client.status()
            assertTrue(status.timedReminders && !status.shadow && status.serverShadow == false)
            assertTrue(requireNotNull(status.notificationCeiling) in 0..100)
            val items = client.list(InsightScope(), InsightFeed.Inbox, null).items
            val timed = items.map { client.detail(it.id) }.first { it.confirmedDueAt != null && "create_reminder" in it.actions }
            val due = Instant.parse(timed.confirmedDueAt)
            assertTrue(due.isAfter(Instant.now().plusSeconds(3600)))
            for (choice in ReminderTiming.entries) {
                val custom = due.minusSeconds(600).takeIf { choice == ReminderTiming.Custom }
                val result = client.preview(timed, "create_reminder", InsightReminder(choice, custom))
                assertTrue(result.id.isNotBlank() && result.description.isNotBlank() && result.requiresApproval)
            }
            verifyDelivery(client)
        }

    private suspend fun verifyDelivery(client: NetworkInsightRepository) {
        val original = client.preferences()
        require(original.shadow == false && original.respectAvailability == false && original.focusUntil == null)
        assertEquals(false, original.reflectOnFeedback)
        val until = Instant.now().plusSeconds(3600).truncatedTo(ChronoUnit.MILLIS)
        try {
            client.update(original, original.copy(respectAvailability = true, focusUntil = until.toString(), dailyLimit = 0))
            val focused = client.preferences()
            assertEquals(until, Instant.parse(focused.focusUntil))
            assertTrue(focused.dailyLimit == 0 && focused.respectAvailability == true)
            client.update(focused, focused.copy(shadow = true, focusUntil = null))
            val preview = client.preferences()
            assertTrue(client.status().shadow && preview.shadow == true && preview.focusUntil == null)
        } finally {
            val current = client.preferences()
            client.update(current, original.copy(revision = current.revision))
        }
        val restored = client.preferences()
        assertTrue(restored == original.copy(revision = restored.revision) && !client.status().shadow)
    }
}
