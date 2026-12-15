package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.GoalStep
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.network.dto.insights.InsightContinuityDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightStatusDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightContinuityMappingsTest {
    private val personal = InsightScope()
    private val scoped = InsightScope("proj", "agent")

    @Test fun legacyServersDoNotOfferThePageAndInvalidLinksAreNotRoutable() {
        val legacy = """{"available":true,"shadow":false,"running":true,"modelEnabled":false,"actionsEnabled":false,"serverTime":"now"}"""
        assertFalse(Json.decodeFromString<InsightStatusDto>(legacy).toDomain().continuityEnabled)
        val result =
            """
            {"revision":34,"rememberFeedback":true,"smartCatchUp":true,"backgroundInvestigations":false,"reviewBehavior":false,
            "goals":[{"id":"g","title":"Publish","state":"active","steps":[{"label":"Review","done":false,"detail":""}],
            "matches":["i1","../bad","i1"]}],"groups":[{"title":"Launch","summary":"Waiting","itemIds":["i1","/other"],"urgent":true}],
            "signals":[{"id":"s","kind":"deadline","reason":"wrong_timing","expiresAt":"later"}],"reflections":["Review changes."],
            "commands":["ignored"]}
            """.trimIndent()
        val value = Json { ignoreUnknownKeys = true }.decodeFromString<InsightContinuityDto>(result).toDomain()
        assertEquals(34L, value.revision)
        assertEquals(listOf("i1"), value.goals.single().matches)
        assertEquals(listOf("i1"), value.groups.single().itemIds)
        assertEquals("wrong_timing", value.signals.single().reason)
        assertEquals("Review changes.", value.reflections.single())
    }

    @Test fun scopedSettingsSendOnlyTheSelectedFlagAndResetsCannotClearOtherDestinations() {
        val prefix = """{"revision":8,"projectId":"proj","assistantId":"agent","action":"""
        val change = ContinuityChange.Settings(rememberFeedback = false)
        assertEquals(prefix + """"settings","rememberFeedback":false}""", change.command(scoped, 8).toString())
        assertEquals(prefix + """"reset","id":"s"}""", ContinuityChange.Reset("s").command(scoped, 8).toString())
        assertEquals(prefix + """"reset"}""", ContinuityChange.Reset().command(scoped, 8).toString())
        assertEquals(prefix + """"delete_goal","id":"g"}""", ContinuityChange.DeleteGoal("g").command(scoped, 8).toString())
    }

    @Test fun stepsAreBoundedAndOnlyManualChecksAreSentAsDone() {
        val create = ContinuityChange.SaveGoal(null, "  Goal ", "active", listOf(GoalStep("Review", true)))
        assertEquals(
            """{"revision":1,"action":"save_goal","title":"Goal","state":"active","steps":[{"label":"Review","done":true}]}""",
            create.command(personal, 1).toString(),
        )
        for (line in listOf("pr org/app#42", "npm @org/test@1.0.0", "consumer org/test a@2.1.1", "release org/app soon")) {
            val step = GoalStep(line, true)
            assertTrue(step.automatic)
            val json = create.copy(id = "g", steps = listOf(step.copy(detail = "Verified by server"))).command(scoped, 2)
            assertTrue(json.toString().contains(""""done":false"""))
            assertFalse(json.toString().contains("detail"))
        }
        assertFalse(GoalStep("Release review").automatic)
        val maximum = List(10) { GoalStep(it.toString() + "s".repeat(179)) }
        assertTrue(create.copy(title = "a".repeat(100), steps = maximum).valid)
        assertFalse(create.copy(title = "a".repeat(101)).valid)
        assertFalse(create.copy(steps = maximum + GoalStep("Another")).valid)
        val duplicate = create.copy(steps = listOf(GoalStep("Read"), GoalStep(" Read ")))
        assertFalse(duplicate.valid)
        assertThrows(InsightFailure::class.java) { duplicate.command(personal, 1) }
        assertFalse(create.copy(steps = listOf(GoalStep("s".repeat(181)))).valid)
        assertThrows(InsightFailure::class.java) { create.copy(steps = emptyList()).command(personal, 1) }
    }
}
