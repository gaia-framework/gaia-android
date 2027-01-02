package com.gaiaframework.gaia.feature.code

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCheck
import com.gaiaframework.code.CodeProject
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.FailureEvidence
import com.gaiaframework.code.Membership
import com.gaiaframework.code.SessionBrowser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskOverviewTest {
    private val capabilities = CodeCapabilities(enabled = true, version = 1, projects = true, archive = true, failureRecovery = true)
    private val blocked = CodeSession("blocked", "Blocked", "Repo", "b", "host", "m", "blocked", 4, "now")
    private val running = blocked.copy(id = "running", title = "Active", state = "running")
    private val review =
        blocked.copy(
            id = "review",
            title = "Review",
            state = "review",
            review = CodeReview("r", "", checks = listOf(CodeCheck("check", "passed"))),
        )
    private val rows = listOf(blocked.copy(version = 3), running, review, blocked, blocked.copy(version = 1))
    private val catalog = CodeProjects(17, listOf(CodeProject("p", "Project", false)), listOf(Membership("blocked", true, "p")))
    private val initial = CodeState(permissions = capabilities, sessions = rows, projects = catalog)

    private fun archive(task: CodeSession) =
        initial.copy(
            projects = catalog.copy(items = listOf(Membership(task.id, true, "p", task.version))),
        )

    private fun assertCounts(
        state: CodeState,
        expected: List<Int>,
    ) {
        val overview = TaskOverview(state)
        assertEquals(expected, TaskStatus.entries.map(overview::count) + overview.archivedCount)
    }

    @Test
    fun archiveAndRestoreUseTaskVersionAndTheSameRowsForEveryFilter() {
        val original = listOf(3, 1, 1, 1, 0)
        val hidden = archive(blocked).copy(status = TaskStatus.ATTENTION)
        assertCounts(initial, original)
        assertCounts(hidden, listOf(2, 0, 1, 1, 1))
        assertTrue(TaskOverview(hidden).visible.isEmpty())
        assertCounts(initial.copy(projects = hidden.projects), listOf(2, 0, 1, 1, 1))
        assertCounts(initial, original)
        assertCounts(archive(review), listOf(2, 1, 1, 0, 1))
        assertCounts(initial, original)
        val query = hidden.copy(browser = SessionBrowser(query = "Blocked", projectId = "p"))
        assertCounts(query, listOf(0, 0, 0, 0, 1))
        assertEquals(listOf(blocked), TaskOverview(query.copy(browser = query.browser.copy(archived = true))).visible.single().sessions)
        assertCounts(hidden.copy(sessions = rows + blocked.copy(version = 5)), original)
        assertCounts(archive(running), original)
        assertTrue(TaskOverview(initial.copy(projects = null)).waiting)
        assertFalse(TaskOverview(initial.copy(permissions = capabilities.copy(archive = false), projects = null)).waiting)
    }

    @Test
    fun acknowledgmentCannotMuteAnotherFailureOrApproval() {
        val issue = FailureEvidence("a", "verification", "failed")
        val task = review.copy(failure = issue)
        val state = initial.copy(sessions = listOf(task, running.copy(attentionReason = "approval")))
        assertCounts(state, listOf(2, 2, 1, 1, 0))
        val acknowledged = state.copy(projects = catalog.copy(items = listOf(Membership("review", false, acknowledgedFailureId = "a"))))
        assertCounts(acknowledged, listOf(2, 1, 1, 1, 0))
        assertCounts(acknowledged.copy(sessions = listOf(task.copy(failure = issue.copy(id = "b")))), listOf(1, 1, 0, 1, 0))
    }
}
