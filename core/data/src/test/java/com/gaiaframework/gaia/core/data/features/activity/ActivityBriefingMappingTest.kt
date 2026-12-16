package com.gaiaframework.gaia.core.data.features.activity

import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.AssignmentAlerts
import com.gaiaframework.gaia.core.model.activity.AssignmentReference
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.PlanSource
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.network.dto.activity.ActivityBriefingDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ActivityBriefingMappingTest {
    private val json = Json { explicitNulls = false }
    private val sample =
        """
        {
          "asOf":"2027-03-11T19:21:32Z","revision":9,"learning":false,"alerts":"inbox",
          "goals":[],"items":[],"routines":[],"lessons":[],"suggestions":[],"total":0,"partial":[]
        }
        """.trimIndent()
    private val dto = json.decodeFromString<ActivityBriefingDto>(sample)
    private val briefing = dto.toBriefing(InsightScope("p", "a"))

    @Test
    fun reviewSendsExactCheckpointAndScopeOnlyOnCompleteReads() {
        val body = briefing.body(BriefingAction.Seen)
        assertEquals(setOf("action", "asOf", "revision", "projectId", "assistantId"), body.keys)
        assertEquals("9", body["revision"].toString())
        assertEquals("\"2027-03-11T19:21:32Z\"", body["asOf"].toString())
        assertEquals("\"p\"", body["projectId"].toString())
        assertEquals("\"a\"", body["assistantId"].toString())
        assertThrows(ActivityFailure::class.java) { briefing.copy(partial = listOf("task")).change(BriefingAction.Seen) }
    }

    @Test
    fun personalSettingsSendExplicitLearningOptOut() {
        val body = dto.toBriefing(InsightScope()).body(BriefingAction.Settings(AssignmentAlerts.Important, false))
        assertEquals(setOf("action", "revision", "alerts", "learning"), body.keys)
        assertEquals("\"important\"", body["alerts"].toString())
        assertEquals("false", body["learning"].toString())
        assertThrows(ActivityFailure::class.java) { dto.copy(alerts = "unknown").toBriefing(InsightScope()) }
    }

    @Test
    fun planningSourcesAreExclusiveAndDoNotGrantPermission() {
        val personal = dto.toBriefing(InsightScope())
        val replan = BriefingAction.Plan(PlanSource.Replan(AssignmentReference("source", 17)))
        assertEquals(setOf("action", "revision", "assignmentId", "assignmentRevision"), personal.body(replan).keys)
        assertEquals("17", personal.body(replan)["assignmentRevision"].toString())
        val free = BriefingAction.Plan(PlanSource.Text("Review the draft", emptyList()))
        assertFalse(personal.body(free).containsKey("milestones"))
        val proposal = BriefingAction.Propose("staged", "Review", listOf("A", "after 1: B"))
        assertEquals(setOf("action", "revision", "planId", "title", "steps"), personal.body(proposal).keys)
    }

    private fun ActivityBriefing.body(action: BriefingAction) = json.parseToJsonElement(json.encodeToString(change(action))).jsonObject
}
