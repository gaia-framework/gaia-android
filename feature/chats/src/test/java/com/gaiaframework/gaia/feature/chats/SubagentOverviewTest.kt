package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentProgressReport
import org.junit.Assert.assertEquals
import org.junit.Test

class SubagentOverviewTest {
    private val worker = Subagent("child", "parent", "parent", "conversation", "open", 1)

    @Test
    fun `retained worker never inherits historical active or approval badges`() {
        for (status in listOf("running", "queued", "waiting_for_approval")) {
            assertEquals("Ready", workerStatus(worker.copy(latestRunStatus = status)))
        }
    }

    @Test
    fun `newly admitted queued assignment remains queued before acquiring current run`() {
        assertEquals("Queued", workerStatus(worker.copy(latestRunId = "new", latestRunStatus = "queued")))
        assertEquals(
            "Queued",
            workerStatus(worker.copy(latestRunId = "new", latestRunStatus = "running", latestRunStatusDetail = "queued_subagent")),
        )
    }

    @Test
    fun `progress reports keep assignment chronology when sequence restarts`() {
        val earlier = SubagentProgressReport("old", "child", "first", "parent", 3, "Earlier", "2026-10-21T10:00:00Z")
        val later = SubagentProgressReport("new", "child", "second", "next", 1, "Later", "2026-10-21T11:00:00Z")
        assertEquals(listOf("old", "new"), listOf(later, earlier).sortedWith(subagentReportOrder).map { it.id })
    }

    @Test
    fun `approval overview remains visible before inspecting child recovery`() {
        assertEquals(
            "Needs approval",
            workerStatus(
                worker.copy(
                    currentRunId = "current",
                    currentRunStatus = "running",
                    currentRunStatusDetail = "waiting_for_approval",
                ),
            ),
        )
    }

    @Test
    fun `closed worker overrides historical running state`() {
        assertEquals("Closed", workerStatus(worker.copy(state = "closed", currentRunStatus = "running")))
        assertEquals("Closing", workerStatus(worker.copy(state = "closing", currentRunStatus = "waiting_for_approval")))
    }

    @Test
    fun `retained worker shows last activity instead of elapsed execution time`() {
        val settled = worker.copy(createdAt = "2026-10-20T20:00:00Z", lastActivityAt = "2026-10-20T20:01:05Z")
        assertEquals(" - Last active 2026-10-20T20:01:05Z", elapsedLabel(settled))
    }

    @Test
    fun `active worker does not count idle gaps as execution time`() {
        val active =
            worker.copy(
                currentRunId = "run",
                createdAt = "2026-10-20T20:00:00Z",
                lastActivityAt = "2026-10-20T20:00:01Z",
            )
        assertEquals(" - Last active 2026-10-20T20:00:01Z", elapsedLabel(active))
    }

    @Test
    fun `older server without timestamps does not invent an elapsed duration`() {
        assertEquals("", elapsedLabel(worker))
        assertEquals("", elapsedLabel(worker.copy(createdAt = "invalid")))
    }

    @Test
    fun `completed worker ignores status left on an absent current Run`() {
        assertEquals("Completed", workerStatus(worker.copy(currentRunStatus = "waiting_for_approval", latestRunStatus = "completed")))
    }

    @Test
    fun `settled assignment outcome stays separate from retained worker lifecycle`() {
        assertEquals("Ready", workerStatus(worker))
        assertEquals("Completed", workerStatus(worker.copy(latestRunStatus = "completed")))
        assertEquals("Stopped", workerStatus(worker.copy(latestRunStatus = "cancelled")))
        assertEquals("Needs attention", workerStatus(worker.copy(latestRunStatus = "failed")))
        val waiting = worker.copy(currentRunId = "current", currentRunStatus = "running", currentRunStatusDetail = "waiting_for_subagents")
        assertEquals("Waiting", workerStatus(waiting))
        assertEquals("Subagents - 1 active", subagentRunLabel(listOf(waiting)))
    }

    @Test
    fun `canonical active details cannot override terminal or retained lifecycle`() {
        val waiting = worker.copy(currentRunId = "current", currentRunStatus = "running", currentRunStatusDetail = "waiting_for_subagents")
        assertEquals("Waiting", workerStatus(waiting))
        assertEquals("Closed", workerStatus(waiting.copy(state = "closed")))
        assertEquals("Closing", workerStatus(waiting.copy(state = "closing")))
        assertEquals("Completed", workerStatus(waiting.copy(currentRunStatus = "completed")))
        assertEquals("Needs attention", workerStatus(waiting.copy(currentRunStatus = "failed")))
        assertEquals("Stopped", workerStatus(waiting.copy(currentRunStatus = "cancelled")))
        assertEquals("Queued", workerStatus(waiting.copy(currentRunStatusDetail = "queued_subagent")))
        assertEquals("Ready", workerStatus(waiting.copy(currentRunId = null, latestRunStatus = "running")))
        assertEquals(
            "Completed",
            workerStatus(worker.copy(latestRunId = "last", latestRunStatus = "completed", latestRunStatusDetail = "queued_subagent")),
        )
    }

    @Test
    fun `active worker does not inherit an older Runs approval status`() {
        assertEquals("Working", workerStatus(worker.copy(currentRunId = "current", latestRunStatus = "waiting_for_approval")))
    }
}
