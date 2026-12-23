package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.InspectedAssignment
import com.gaiaframework.gaia.core.model.InspectedAttempt
import com.gaiaframework.gaia.core.model.InspectionNode
import com.gaiaframework.gaia.core.model.InspectionTree
import com.gaiaframework.gaia.core.model.RunContext
import com.gaiaframework.gaia.core.model.RunInspection
import com.gaiaframework.gaia.core.model.RunUsage
import com.gaiaframework.gaia.core.model.TeamInspection
import com.gaiaframework.gaia.core.model.TeamTurnSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamInspectionPresentationTest {
    private fun at(second: Int) = "2026-01-01T00:00:0${second}Z"

    private val initial = InspectedAttempt(1, "a", "completed", at(1), at(4), "revise", at(5), 1000, 0, false, false)
    private val revised = initial.copy(attempt = 2, childRunId = "b", admittedAt = at(5), completedAt = at(7), revisionRequested = true)
    private val writer = InspectedAssignment("draft", "writer", "accepted", emptyList(), null, listOf(initial, revised))
    private val parallel = writer.copy(key = "other", attempts = listOf(initial.copy(childRunId = "c", admittedAt = at(2))))
    private val team =
        TeamInspection(
            TeamTurnSummary("complete", 2, 2, 3),
            false,
            at(0),
            at(8),
            2,
            emptyList(),
            listOf(writer, parallel),
            emptyList(),
        )

    private fun node(
        id: String,
        usage: RunUsage,
    ) = InspectionNode(id, "completed", at(1), usage, parentRunId = "root")

    private val root = node("root", RunUsage(inputTokens = 3)).copy(parentRunId = null)
    private val first = node("a", RunUsage(inputTokens = 10, reportedCostMicroUnits = 0))
    private val retry = node("b", RunUsage(inputTokens = 4, estimatedCostMicroUnits = 6))
    private val other = node("c", RunUsage(missingTokenReports = 1, unpriced = 1))
    private val total = RunUsage(inputTokens = 17, reportedCostMicroUnits = 0, estimatedCostMicroUnits = 6)
    private val tree = InspectionTree(listOf(root, first, retry, other), total, false)
    private val run =
        RunInspection(
            runId = "root",
            status = "completed",
            createdAt = at(0),
            context = RunContext(),
            usage = root.usage,
            timeline = emptyList(),
            gaps = emptyList(),
            tree = tree,
        )

    @Test
    fun retainedActivityUsesOneTimeScaleAndNoDoubleCounting() {
        val view = TeamInspectionView(team, run)
        assertEquals(listOf("a", "c", "b"), view.attempts.map { it.child?.runId })
        assertEquals(0.125f to 0.375f, view.position(view.attempts[0]))
        assertEquals(0.25f to 0.25f, view.position(view.attempts[1]))
        assertEquals("draft · Attempt 1", view.peer("a"))
        assertEquals("draft · Attempt 2", view.peer("b"))
        assertEquals(total, view.total)
        assertEquals(root.usage, view.lead)
        val usage = view.attempts.knownUsage()
        assertEquals(14L, usage.inputTokens)
        assertNull(usage.outputTokens)
        assertEquals(1L, usage.missingTokenReports)
        assertEquals(1L, usage.unpriced)
        assertEquals(0L, usage.reportedCostMicroUnits)
        assertEquals(6L, usage.estimatedCostMicroUnits)
        assertEquals(retry.usage, view.revisions.knownUsage())
        assertEquals(10L, listOf(view.attempts.first(), view.attempts.first()).knownUsage().inputTokens)
    }

    @Test
    fun olderHistoryDoesNotCombineDifferentTasksThatShareTheCurrentRole() {
        val view = TeamInspectionView(team, run)
        assertEquals(setOf("Task · draft", "Task · other"), view.byWorker.keys)
        val usage = view.byWorker.mapValues { it.value.knownUsage() }
        assertEquals(14L, usage.getValue("Task · draft").inputTokens)
        assertNull(usage.getValue("Task · other").inputTokens)
        assertEquals("Current role · writer", view.attempts.first().workerLabel)
    }

    @Test
    fun workerReuseUsesTheOrdinalWhileEachAttemptKeepsItsOriginalRole() {
        val task = writer.copy(attempts = listOf(initial.copy(worker = 1, role = "first role"), revised.copy(worker = 2)))
        val reused = parallel.copy(attempts = listOf(parallel.attempts.single().copy(worker = 1)))
        val view = TeamInspectionView(team.copy(assignments = listOf(task, reused)), run)
        assertEquals(listOf("a", "c"), view.byWorker.getValue("Worker 1").map { it.child?.runId })
        assertEquals("Worker 1 · first role", view.attempts.first().workerLabel)
        assertEquals("Worker 2 · Current role · writer", view.attempts.last().workerLabel)
        assertEquals(retry.usage, view.byWorker.getValue("Worker 2").knownUsage())
    }

    @Test
    fun missingDuplicateAndUnrelatedRunsNeverProvideNavigationOrChildCosts() {
        val incomplete = tree.copy(nodes = listOf(root, first, first, retry.copy(parentRunId = "unrelated")))
        val view = TeamInspectionView(team, run.copy(tree = incomplete))
        assertTrue(view.partial)
        assertTrue(view.attempts.all { it.child == null })
        assertNull(view.attempts.knownUsage().inputTokens)
        assertNull(TeamInspectionView(team, run.copy(tree = null)).total)
        val ambiguous = team.copy(assignments = listOf(writer, writer))
        assertEquals("Unknown attempt", TeamInspectionView(ambiguous, run).peer("a"))
        assertTrue(TeamInspectionView(ambiguous, run).attempts.all { it.child == null })
    }

    @Test
    fun unavailableOrInvertedIntervalsStayUnknown() {
        val pending = initial.copy(completedAt = null)
        val inverted = revised.copy(admittedAt = at(8))
        val malformed = writer.copy(attempts = listOf(pending, inverted))
        val view = TeamInspectionView(team.copy(assignments = listOf(malformed)), run)
        assertTrue(view.attempts.all { it.elapsed == null && view.position(it) == null })
    }

    @Test
    fun graphKeepsMultiplePrerequisitesAndOrphansExactlyOnce() {
        val review = writer.copy(key = "review", dependsOn = listOf("draft", "other"))
        val cycle = writer.copy(key = "loop", dependsOn = listOf("loop"))
        val orphan = writer.copy(key = "orphan", dependsOn = listOf("missing"))
        val levels = assignmentLevels(listOf(review, writer, cycle, orphan, parallel))
        assertEquals(listOf(0 to writer, 0 to parallel, 1 to review, null to cycle, null to orphan), levels)
    }
}
