package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.model.WorkflowBinding
import com.gaiaframework.gaia.core.model.WorkflowBindingOrigin
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkflowWatcherLinkTest {
    private val origin = WorkflowBindingOrigin("binding", 4, "watcher", "event")

    private fun binding(
        kind: String = "watcher",
        id: String = "watcher",
        mode: String? = null,
    ) = WorkflowBinding(
        "binding",
        1,
        "retired",
        buildJsonObject {
            put("kind", kind)
            put("id", id)
            mode?.let { put("mode", it) }
        },
    )

    @Test
    fun retainedCheckSurvivesBindingRetirementAndHasPriorityOverTheEvent() {
        assertEquals("watchers/watcher/checks/check", origin.copy(watcherCheckId = "check").watcherLink(emptyList())?.route)
        assertNull(origin.copy(watcherCheckId = "../other").watcherLink(listOf(binding())))
    }

    @Test
    fun historicalMatchUsesOnlyTheSameScopedWatcherAndItemLinksToHistory() {
        for (mode in listOf(null, "per-match")) {
            assertEquals("watchers/watcher/checks/event", origin.watcherLink(listOf(binding(mode = mode)))?.route)
        }
        assertEquals("watchers?watcher=watcher", origin.watcherLink(listOf(binding(mode = "per-item")))?.route)
        assertNull(origin.watcherLink(listOf(binding(id = "other"))))
        assertNull(origin.watcherLink(listOf(binding("device"))))
        assertNull(origin.watcherLink(listOf(binding(mode = "future"))))
        assertNull(origin.watcherLink(emptyList()))
    }
}
