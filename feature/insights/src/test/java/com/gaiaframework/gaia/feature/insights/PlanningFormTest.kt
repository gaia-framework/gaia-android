package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.model.insights.GoalStep
import com.gaiaframework.gaia.core.model.insights.InsightGoal
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.PlanningQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime

class PlanningFormTest {
    private val now = Instant.parse("2027-03-14T00:00:00Z")
    private val form =
        PlanningForm(
            InsightScope(),
            7,
            "America/New_York",
            null,
            LocalDateTime.parse("2027-03-14T02:30:00"),
            window = WindowChoice.Until,
        )

    @Test fun allGoalPickersRequireAnActiveGoalWithSomethingLeftToDo() {
        val step = GoalStep("Release")
        val goal = InsightGoal("id", "Goal", "active", listOf(step), emptyList())
        assertEquals(true, goal.availableForPlanning)
        assertEquals(false, goal.copy(state = "paused").availableForPlanning)
        assertEquals(false, goal.copy(steps = emptyList()).availableForPlanning)
        assertEquals(false, goal.copy(steps = listOf(step.copy(done = true))).availableForPlanning)
    }

    @Test fun limitsElapsedTimeAcrossTheSpringClockChange() {
        val until = LocalDateTime.parse("2027-03-14T20:00:00")
        assertNotNull(form.copy(start = until).query(now))
        assertNull(form.copy(start = until.plusMinutes(1)).query(now))
        val goal = form.copy(goalId = "goal", start = until.plusDays(41))
        assertNotNull(goal.query(now))
        assertNull(goal.copy(start = goal.start.plusMinutes(1)).query(now))
        assertNull(goal.copy(scenario = ScenarioChoice.Busy, end = goal.start.plusMinutes(1)).query(now))
    }

    @Test fun refusesGapsOverlapsAndPastTimes() {
        assertNull(form.query(now))
        val overlapping = form.copy(start = LocalDateTime.parse("2027-11-07T01:15:00"))
        assertNull(overlapping.query(Instant.parse("2027-11-07T00:00:00Z")))
        assertNull(form.copy(start = LocalDateTime.parse("2026-11-01T11:15:00")).query(now))
        val valid = form.copy(start = LocalDateTime.parse("2027-03-14T03:30:00"))
        assertEquals(PlanningQuery.Available(until = Instant.parse("2027-03-14T07:30:00Z")), valid.query(now))
    }
}
