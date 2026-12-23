package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.network.dto.RunEvaluationSampleDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class RunEvaluationExportTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun exportsOnlyTeamAggregates() {
        val sample =
            json.decodeFromString<RunEvaluationSampleDto>(
                """{"version":1,"status":"completed","partial":false,"prompt":"private","approvals":[],"children":[],
                "tools":[{"tool":"team_decide","status":"completed","input":"private"}],
                "team":{"status":"partial","tasks":3,"accepted":2,"abandoned":1,"attempts":4,"retries":1,
                "dependencies":2,"messages":3,"delivered":1,"taskDescriptions":["private"],"findings":["private"],
                "reasoning":"private","notes":["private"],
                "tree":{"partial":false,"runId":"private","inputTokens":82,"outputTokens":14,"reportedCostMicroUnits":0}}}""",
            )
        val exported = sample.export()
        assertFalse(exported.contains("private"))
        val saved = json.decodeFromString<RunEvaluationSampleDto>(exported)
        val usage = RunEvaluationSampleDto.Tree(false, 82, 14, 0)
        assertEquals(RunEvaluationSampleDto.Team("partial", 3, 2, 1, 4, 1, 2, 3, 1, usage), saved.team)
        assertEquals("team_decide", saved.tools.single().tool)
        val partial = sample.copy(team = saved.team?.copy(tree = RunEvaluationSampleDto.Tree(true)))
        assertFalse(partial.export().contains("inputTokens"))
        assertFalse(partial.export().contains("reportedCostMicroUnits"))
    }

    @Test fun legacySampleHasNoTeam() {
        val legacy = """{"version":1,"status":"completed","partial":false,"tools":[],"approvals":[],"children":[]}"""
        val sample = json.decodeFromString<RunEvaluationSampleDto>(legacy)
        assertNull(sample.team)
        assertFalse(sample.export().contains("team"))
    }
}
