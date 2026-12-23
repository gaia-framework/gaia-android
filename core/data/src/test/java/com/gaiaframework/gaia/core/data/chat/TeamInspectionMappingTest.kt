package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.network.dto.InspectionTurnDto
import com.gaiaframework.gaia.core.network.dto.RunInspectionDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamInspectionMappingTest {
    private val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    private val header = """"runId":"r","status":"running","createdAt":"2026-01-01T00:00:00Z","usage":{}"""
    private val body = """$header,"context":{},"gaps":[],"timeline":[]"""
    private val summary = """"status":"active","tasks":2,"accepted":1,"attempts":3"""

    @Test
    fun metadataOnlyIncludingClosedAndPendingWaits() {
        val model =
            json
                .decodeFromString<RunInspectionDto>(
                    """
                    {$body,"team":{$summary,"partial":true,"peakConcurrentAttempts":2,
                    "allowances":[{"resource":"costMicroUnits","limit":9000000000,"used":2,"remaining":8999999998}],
                    "assignments":[{"key":"audit","role":"checker","state":"active","dependsOn":["source"],
                    "dependencyWaitMs":0,"instructions":"private","attempts":[
                    {"attempt":2,"childRunId":"retry","status":"active","revisionRequested":true,"worker":2,"role":"earlier",
                    "pendingApproval":true,"approvalWaitMs":120,"reason":"private","result":"private"}]}],
                    "messages":[{"senderRunId":"worker","recipientRunId":"retry","queuedAt":"2026-01-01T00:00:01Z",
                    "status":"pending","text":"private"}]}}
                    """.trimIndent(),
                ).toInspectionModel()
        val team = requireNotNull(model.team)
        assertTrue(team.partial)
        assertEquals(2, team.peakConcurrentAttempts)
        assertEquals(8_999_999_998L, team.allowances.single().remaining)
        val task = team.assignments.single()
        assertTrue(task.reviews.isEmpty())
        assertEquals(0L, task.dependencyWaitMs)
        val attempt = task.attempts.single()
        assertEquals(2, attempt.worker)
        assertEquals("earlier", attempt.role)
        assertTrue(attempt.revisionRequested)
        assertTrue(attempt.pendingApproval)
        assertEquals(120L, attempt.approvalWaitMs)
        assertNull(attempt.reviewWaitMs)
        assertNull(team.messages.single().retrievedAt)
        assertFalse(model.toString().contains("private"))
    }

    @Test
    fun reviewHistoryPreservesUnassignedAndRepeatedDecisionsInTimeOrder() {
        val response =
            """
            {$body,"team":{$summary,"partial":false,"allowances":[],"messages":[],
            "assignments":[{"key":"audit","role":"reviewer","state":"accepted","dependsOn":[],"attempts":[],
            "reviews":[
            {"decision":"block","decidedAt":"2026-01-01T00:00:01.002Z","actor":"lead","attempt":1,"reason":"private"},
            {"decision":"block","decidedAt":"2026-01-01T00:00:01Z","actor":"user"},
            {"decision":"accept","decidedAt":"2026-01-01T00:00:01.002Z","actor":"user","attempt":1}
            ]}]}}
            """.trimIndent()
        val run = json.decodeFromString<RunInspectionDto>(response).toInspectionModel()
        val assignment = requireNotNull(run.team).assignments.single()
        assertEquals(listOf(null, 1, 1), assignment.reviews.map { it.attempt })
        assertEquals(listOf("block", "block", "accept"), assignment.reviews.map { it.decision })
        assertEquals(listOf("user", "lead", "user"), assignment.reviews.map { it.actor })
        assertFalse(assignment.toString().contains("private"))
    }

    @Test
    fun oldResponsesRemainTeamFreeAndTurnSummariesDoNotContainTaskData() {
        assertNull(json.decodeFromString<RunInspectionDto>("{$body}").toInspectionModel().team)
        val turn = """$header,"childRuns":0,"toolCalls":0"""
        assertNull(json.decodeFromString<InspectionTurnDto>("{$turn}").team)
        val parsed = json.decodeFromString<InspectionTurnDto>("""{$turn,"team":{$summary,"tasksContent":"private"}}""")
        assertEquals(3, parsed.team?.attempts)
        assertFalse(parsed.toString().contains("private"))
    }
}
