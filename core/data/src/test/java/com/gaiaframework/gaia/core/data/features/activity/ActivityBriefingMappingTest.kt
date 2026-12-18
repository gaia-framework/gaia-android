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
    fun planningUsesExplicitSettingsAndVersionedRoutineInputs() {
        val extended =
            """
            ${sample.dropLast(1)},
            "planning":{"autoReplan":true,"maxReplans":1,"limit":3,"suggestPlans":false,"suggestRoutines":true},
            "recommendations":[{"assignmentId":"test","assignmentRevision":7,"title":"Update","reason":"Changed"}],
            "linkableGoals":[{"id":"g","title":"Review"}],
            "reliability":{"verified":3,"confirmed":1,"uncertain":2,"failed":1,"corrected":0,"reversed":0}}
            """.trimIndent()
        val current = json.decodeFromString<ActivityBriefingDto>(extended).toBriefing(InsightScope("project", "assistant"))
        assertEquals(2, current.reliability?.uncertain)
        assertEquals(7L, current.recommendations.single().assignmentRevision)
        val settings = current.body(BriefingAction.Planning(requireNotNull(current.planning)))
        assertEquals("true", settings["autoReplan"].toString())
        assertFalse(settings.containsKey("limit"))
        val goal = current.body(BriefingAction.Objective("Review", listOf("Verify"), null, current.linkableGoals.single().id))
        assertEquals("\"g\"", goal["insightGoalId"].toString())
        val edit = current.body(BriefingAction.EditRoutine("r", 2, "Checks", emptyMap(), false))
        assertEquals("{}", edit["defaults"].toString())
        assertEquals("false", edit["enabled"].toString())
        val restore = current.body(BriefingAction.RestoreRoutine("r", 3, 1))
        assertEquals("3", restore["version"].toString())
        assertEquals("1", restore["restoreVersion"].toString())
        val run = current.body(BriefingAction.Plan(PlanSource.Routine("r", mapOf("p1" to "test/demo"))))
        assertEquals("{\"p1\":\"test/demo\"}", run["inputs"].toString())
        assertFalse(run.containsKey("enabled"))
    }

    @Test
    fun routinesExposeOnlyProvidedVersionsAndExecutionReferences() {
        val routines =
            """
            [{
              "id":"r","title":"Use checks","version":2,"enabled":true,"uses":1,"steps":["Review"],
              "history":[{"version":1,"title":"Previous","enabled":false,
              "parameters":[{"key":"p1","label":"Source","kind":"repository","value":"sample/fork"}]}],
              "executions":[{"assignmentId":"a","version":1,"title":"Check",
              "status":"waiting","updatedAt":"2027-03-12T17:12:34Z"}]
            },{"id":"original","title":"Original","uses":2,"steps":["Review"]}]
            """.trimIndent()
        val payload = sample.replace("\"routines\":[]", "\"routines\":$routines")
        val saved = json.decodeFromString<ActivityBriefingDto>(payload).toBriefing(InsightScope()).routines
        val previous = saved.first().history.single()
        assertEquals(false, previous.enabled)
        assertEquals("sample/fork", previous.parameters?.single()?.value)
        assertEquals(
            "a",
            saved
                .first()
                .executions
                .single()
                .assignmentId,
        )
        assertEquals(
            1L,
            saved
                .first()
                .executions
                .single()
                .version,
        )
        assertEquals(emptyList<Any>(), saved.last().executions)
    }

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

    @Test fun adviceRequiresLearningAndDismissalOnlySendsTheReviewedScopeAndRevision() {
        val supported = dto.copy(contextualAdvice = true)
        assertFalse(supported.toBriefing(InsightScope()).contextualAdvice)
        val active = supported.copy(learning = true).toBriefing(InsightScope("p", "a"))
        assertEquals(true, active.contextualAdvice)
        val body = active.body(BriefingAction.DismissAdvice("advice"))
        assertEquals(setOf("projectId", "assistantId", "adviceId", "action", "revision"), body.keys)
        assertEquals("\"dismissAdvice\"", body["action"].toString())
        assertEquals("9", body["revision"].toString())
    }

    private fun ActivityBriefing.body(action: BriefingAction) = json.parseToJsonElement(json.encodeToString(change(action))).jsonObject
}
