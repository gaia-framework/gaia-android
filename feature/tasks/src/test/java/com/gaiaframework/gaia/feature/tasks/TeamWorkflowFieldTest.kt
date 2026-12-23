package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.model.AgentTeamPreset
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class TeamWorkflowFieldTest {
    @Test
    fun workflowPinsAndRemovesBothTeamFieldsTogether() {
        val node = JsonObject(mapOf("instructions" to JsonPrimitive("Check the results")))
        val pinned = setWorkflowTeam(node, AgentTeamPreset("team", "Review", emptyList(), 4))
        assertEquals(JsonPrimitive("team"), pinned["teamId"])
        assertEquals(JsonPrimitive(4), pinned["teamRevision"])
        assertEquals(node, setWorkflowTeam(pinned, null))
    }
}
