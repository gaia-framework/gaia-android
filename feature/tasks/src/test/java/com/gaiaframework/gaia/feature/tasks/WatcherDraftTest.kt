package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.model.Watcher
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WatcherDraftTest {
    @Test
    fun statusFiltersCombineWithSearchAndIncludeUnknownStatusesInAll() {
        val source = Json.parseToJsonElement("""{"function":"get_inventory"}""").jsonObject
        val active = Watcher("one", "Parts", "Check supply", "active", source, null, "ongoing", null, null)
        val paused = active.copy(id = "two", status = "paused")
        val future = active.copy(id = "three", status = "new_status")
        val items = listOf(active, paused, future)

        assertEquals(items, items.matchingWatchers("", ""))
        assertEquals(listOf(paused), items.matchingWatchers("  INVENTORY ", "paused"))
        assertEquals(listOf(active), items.matchingWatchers("supply", "active"))
        assertEquals(emptyList<Watcher>(), items.matchingWatchers("absent", "active"))
    }

    @Test
    fun renamingACalendarWatcherPreservesItsBoundSourceAndSchedule() {
        val source =
            Json
                .parseToJsonElement(
                    """{"kind":"tool","function":"get_inventory","arguments":{"sku":"a"},"toolId":"inventory"}""",
                ).jsonObject
        val cadence = Json.parseToJsonElement("""{"recurrenceRule":"0 0 9 * * *","timezone":"UTC"}""").jsonObject
        val watcher = Watcher("one", "Parts", "Watch inventory", "active", source, cadence, "ongoing", null, null)

        val body = WatcherDraft.from(watcher).copy(name = "Bench parts").body(watcher)

        assertEquals(setOf("name"), body.keys)
    }

    @Test
    fun anEventOnlyWatcherBindsTheDeviceAndStreamWithoutCreatingATimer() {
        val draft =
            WatcherDraft(
                instruction = "Watch the bench",
                event = true,
                source = "temperature",
                device = "pi",
                stream = "bench",
                seconds = "",
            )

        val body = draft.body(null)

        assertFalse(body.containsKey("schedule"))
        assertEquals(
            "bench",
            body
                .getValue("observe")
                .jsonObject
                .getValue("streamKey")
                .toString()
                .trim('"'),
        )
    }
}
