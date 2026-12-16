package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.AssignmentAlerts
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.GuidedPlan
import com.gaiaframework.gaia.core.model.insights.InsightScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ActivityPlannerTest {
    @Test
    fun refreshPreservesEditsOnlyWhileTheReviewedPlanMatches() {
        val plan =
            GuidedPlan(
                "plan",
                "Release",
                listOf("Review"),
                emptyList(),
                emptyList(),
                emptyList(),
                DelegatedPermission.Track,
                null,
                null,
                null,
                0,
            )
        val briefing =
            ActivityBriefing(
                InsightScope(),
                2,
                "now",
                null,
                emptyList(),
                0,
                emptyList(),
                AssignmentAlerts.Inbox,
                false,
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                plan,
                null,
            )
        val editor = PlanEditor("Local edit", "Review all", planId = plan.id)
        val state = ActivityState(panel = PlanningPanel.Plan, editor = editor)
        assertEquals(editor, state.withBriefing(briefing).editor)
        val replaced = state.withBriefing(briefing.copy(plan = plan.copy(id = "next")))
        assertEquals("next", replaced.editor.planId)
        assertEquals("Review", replaced.editor.lines)
        assertNotNull(replaced.notice)
    }

    @Test
    fun evidenceLocalizesOnlyATrailingServerTimestamp() {
        val stamp = "2026-12-16T05:00:00.000Z"
        val summary = "Checked $stamp · confirmed"
        assertEquals(summary, summary.localEvidence())
        assertEquals("$summary · ${stamp.localTime()}", "$summary · $stamp".localEvidence())
        assertEquals("$summary · UTCZ", "$summary · UTCZ".localEvidence())
    }

    @Test
    fun objectiveTargetResolvesToEndOfLocalCalendarDayAcrossDst() {
        for (date in listOf(LocalDate.of(2027, 3, 14), LocalDate.of(2027, 11, 7))) {
            val target = PlanEditor(target = date).targetAt
            val midnight = Instant.parse(target).plusSeconds(1).atZone(ZoneId.systemDefault())
            assertEquals(date.plusDays(1), midnight.toLocalDate())
            assertEquals(0, midnight.hour)
        }
    }

    @Test
    fun outlineAndObjectiveHaveSeparateLimits() {
        val input = PlanEditor("Objective", List(17) { "Task $it" }.joinToString("\n"))
        assertNotNull(input.invalid(PlanningPanel.Plan, 16))
        assertNull(input.invalid(PlanningPanel.NewObjective, 16))
        assertNotNull(input.copy(lines = "a".repeat(301)).invalid(PlanningPanel.Plan, 16))
    }

    @Test
    fun onlyChecksCanUseEarlierStepNumbers() {
        fun invalid(last: String) = PlanEditor("Review", "Manual\n$last").invalid(PlanningPanel.Plan, 16)
        assertNotNull(invalid("after 1: Manual step"))
        assertNotNull(invalid("after 1: wait 2027-11-11T00:00:00Z"))
        assertNotNull(invalid("after 2: pr org/project#42"))
        assertNotNull(invalid("after 1,1: pr org/project#42"))
        assertNull(invalid("after 1: pr org/project#42"))
    }

    @Test
    fun dependencyChoicesPreserveTheExactCheckAndEarlierStepNumbers() {
        val step = "after 1,3: pr org/project#42".dependencies()
        assertEquals("after 1,2,3: pr org/project#42", step.line(step.toggle(2)))
        assertEquals("after 1: pr org/project#42", step.line(step.toggle(3)))
        assertEquals("after none: pr org/project#42", step.line(emptyList()))
        assertEquals("pr org/project#42", step.line(null))
    }
}
