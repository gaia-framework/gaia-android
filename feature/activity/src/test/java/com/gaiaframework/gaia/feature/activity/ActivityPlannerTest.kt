package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.AssignmentAlerts
import com.gaiaframework.gaia.core.model.activity.AssignmentReference
import com.gaiaframework.gaia.core.model.activity.AssignmentRoutine
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.GuidedPlan
import com.gaiaframework.gaia.core.model.activity.PlanningOptions
import com.gaiaframework.gaia.core.model.activity.RoutineParameter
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
    fun routineEditsStayBoundToTheirVersionAndManualInputsDoNotInheritClearedDefaults() {
        val field = RoutineParameter("p1", "Repository", "repository", "example/project")
        val source = AssignmentRoutine("a", "Checks", listOf("Check"), 0, version = 3, parameters = listOf(field))
        val form = RoutineDraft(source)
        assertEquals(mapOf("p1" to "example/project"), form.values)
        assertEquals(false, form.dirty)
        val cleared = form.copy(values = mapOf("p1" to ""))
        assertEquals(true, cleared.dirty)
        assertEquals(false, cleared.matches(listOf(source.copy(version = 4))))
        assertEquals(false, cleared.matches(listOf(source.copy(id = "different"))))
        assertEquals(true, cleared.matches(listOf(source.copy(uses = 1))))
        assertEquals(3L, cleared.editAction().version)
        assertEquals(emptyMap<String, String>(), cleared.editAction().defaults)
        val edited = ActivityState(panel = PlanningPanel.UseRoutine, editor = PlanEditor(routine = cleared))
        assertEquals(true, edited.hasUnsavedEdits)
    }

    @Test
    fun routineFieldsKeepLargeKeysAndRejectInvalidOverridesBeforeStaging() {
        val fields =
            listOf(
                RoutineParameter("p100", "When", "date"),
                RoutineParameter("p999", "Repository", "repository", "example/project"),
            )
        val source = AssignmentRoutine("a", "Checks", listOf("Check"), 0, version = 3, parameters = fields)
        val form = RoutineDraft(source)
        assertEquals(emptyMap<String, String>(), form.errors)
        assertEquals(setOf("p100", "p999"), form.values.keys)
        val bad = form.copy(values = mapOf("p100" to "2027-02-29T10:30:00Z", "p999" to "x".repeat(161)))
        assertEquals(setOf("p100", "p999"), bad.errors.keys)
        val fixed = bad.copy(values = mapOf("p100" to "2028-02-29T10:30:00.999-05:00", "p999" to "demo/repo"))
        assertEquals(emptyMap<String, String>(), fixed.errors)
        assertEquals(fixed.values, fixed.editAction().defaults)
        assertNotNull(routineInputError("date", "2027-02-10T10:30Z"))
        assertNotNull(routineInputError("date", "2027-02-10T10:30:00"))
        assertNotNull(routineInputError("date", "2027-03-01T24:00:00Z"))
        assertNull(routineInputError("date", "2027-03-01T10:30:00Z"))
        assertNull(routineInputError("date", ""))
        assertNotNull(routineInputError("repository", "wrong"))
        assertNotNull(routineInputError("message", "two\nlines"))
        assertNull(routineInputError("message", "x".repeat(160)))
    }

    @Test
    fun preferencesRequireConfirmationToDiscardOnlyWhenChanged() {
        val initial = PlanningOptions(true, true, false, 2, 3)

        fun edited(next: PlanningOptions) =
            ActivityState(panel = PlanningPanel.Options, editor = PlanEditor(preferences = PreferenceChanges(initial, next)))
        assertEquals(false, edited(initial).hasUnsavedEdits)
        assertEquals(true, edited(initial.copy(maxReplans = 1)).hasUnsavedEdits)
    }

    @Test
    fun refreshKeepsEditsSeparateFromAnotherDevicesPlan() {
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
        val replan = plan.copy(sourceId = "source", revision = 2)
        assertEquals(true, replan.sourceChanged(AssignmentReference("source", 3)))
        assertEquals(false, replan.sourceChanged(AssignmentReference("source", 2)))
        assertEquals(false, replan.sourceChanged(AssignmentReference("other", 3)))
        val editor = PlanEditor("Local edit", "Review all", planId = plan.id)
        val state = ActivityState(panel = PlanningPanel.Plan, editor = editor, briefing = briefing)
        assertEquals(editor, state.withBriefing(briefing).editor)
        val next = briefing.copy(plan = plan.copy(id = "next"))
        val replaced = state.withBriefing(next)
        assertEquals(editor, replaced.editor)
        assertEquals(true, replaced.planConflict)
        assertEquals(true, replaced.hasUnsavedEdits)
        assertEquals(true, state.withBriefing(briefing.copy(plan = null)).planConflict)
        val clean = state.copy(editor = PlanEditor(plan.title, "Review", planId = plan.id))
        val refreshed = clean.withBriefing(next)
        assertEquals("next", refreshed.editor.planId)
        assertEquals(false, refreshed.planConflict)
        assertNotNull(refreshed.notice)
        val duringRead = clean.copy(busy = true, refreshing = true, editor = editor)
        assertEquals(true, refreshed.preserveEdits(clean, duringRead).planConflict)
        val elsewhere = state.withBriefing(briefing.copy(scope = InsightScope(projectId = "project")))
        assertEquals(PlanEditor(), elsewhere.preserveEdits(clean, duringRead).editor)
        assertNull(elsewhere.panel)
    }

    @Test
    fun aReadKeepsKeystrokesWhileAWriteOrAccessLossDoesNotRestoreTheOldEditor() {
        val before = ActivityState(panel = PlanningPanel.NewObjective, editor = PlanEditor("Initial"))
        val typing = before.copy(busy = true, refreshing = true, editor = PlanEditor("Typed while loading"))
        assertEquals(true, typing.canEditPlan)
        assertEquals(typing.editor, before.preserveEdits(before, typing).editor)
        val writing = typing.copy(refreshing = false)
        assertEquals(false, writing.canEditPlan)
        assertEquals(before.editor, before.preserveEdits(before, writing).editor)
        assertEquals(PlanEditor(), ActivityState().preserveEdits(before, typing).editor)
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
