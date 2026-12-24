package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec
import com.gaiaframework.gaia.core.network.dto.TeamEditDto
import com.gaiaframework.gaia.core.network.dto.TeamPresetDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TeamCoordinationWireTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun legacyWritesHaveNoCoordinationFields() {
        val preset = TeamPresetDto("QA", listOf(AgentTeamRole("A", "Author")))
        assertEquals(setOf("name", "roles"), json.parseToJsonElement(json.encodeToString(preset)).jsonObject.keys)
        assertEquals("""{"key":"A","name":"Author"}""", json.encodeToString(preset.roles.single()))
        assertNull(json.decodeFromString<AgentTeamCatalog>("""{"enabled":true}""").coordinationVersion)
    }

    @Test
    fun coordinationV2OnlyAddsOptedInPolicyAndReadsSourceEvidence() {
        val presets =
            json.decodeFromString<AgentTeamCatalog>(
                """
                {"enabled":true,"coordinationVersion":2,
                 "presets":[{"id":"p","revision":2,"projectId":"project","shareKnowledge":true,"name":"QA",
                 "roles":[{"key":"A","name":"Tester","fallbackModels":["google/flash","openai/small"]}],
                 "tasks":[{"key":"T","role":"A","instructions":"Review","acceptance":"Grade","dependsOn":[],"readResources":["repo"]}]}]}
                """.trimIndent(),
            )
        val preset = presets.presets.single()
        assertEquals(true, presets.supportsCoordination)
        assertEquals(true, presets.supportsProjectCoordination)
        val write =
            TeamPresetDto(
                preset.name,
                preset.roles,
                tasks = preset.tasks,
                projectId = preset.projectId,
                shareKnowledge = preset.shareKnowledge,
            )
        val encoded = json.parseToJsonElement(json.encodeToString(write)).jsonObject
        assertEquals("true", encoded["shareKnowledge"].toString())
        assertEquals(listOf("google/flash", "openai/small"), write.roles.single().fallbackModels)
        assertEquals(listOf("repo"), write.tasks.single().readResources)
        assertEquals(write, json.decodeFromString<TeamPresetDto>(encoded.toString()))
    }

    @Test
    fun boardIncludesEvidenceSourceAndModelUsed() {
        val board =
            json.decodeFromString<AgentTeam>(
                """
                {"rootRunId":"R","revision":4,"sequence":4,"objective":"QA","roles":[],"status":"active","coordinationVersion":2,
                 "knowledge":[{"rootRunId":"previous","taskKey":"T","key":"summary","text":"Two",
                 "artifacts":[{"key":"report","version":4,"title":"Run","text":"OK"}]}],
                 "tasks":[{"key":"T","role":"A","revision":3,"state":"review","instructions":"Run","acceptance":"Check","dependsOn":[],
                 "readResources":["repo"],"attempts":[{"attempt":2,"subagentId":"S","childRunId":"C","status":"completed",
                 "admittedAt":1798055151547,"completedAt":1798055152098,
                 "model":"google/flash","fallbackReason":"provider_unavailable","requirements":{"readResources":["docs"]}}]}]}
                """.trimIndent(),
            )
        val task = board.tasks.single()
        val attempt = task.attempts.single()
        assertEquals("previous", board.knowledge.single().rootRunId)
        assertEquals(
            4,
            board.knowledge
                .single()
                .artifacts
                .single()
                .version,
        )
        assertEquals(listOf("repo"), task.readResources)
        assertEquals(listOf("docs"), attempt.requirements?.readResources)
        assertEquals(1798055151547L, attempt.admittedAt)
        assertEquals(1798055152098L, attempt.completedAt)
        assertEquals("google/flash", attempt.model)
        assertEquals("provider_unavailable", attempt.fallbackReason)
    }

    @Test
    fun templateAndStrategyChangesRoundTrip() {
        val task = AgentTeamTaskSpec("T", "A", "Work", "Check", emptyList(), resources = listOf("docs"), maxAttempts = 2)
        val preset = TeamPresetDto("QA", listOf(AgentTeamRole("A", "Author")), 4L, "hybrid", true, listOf(task), "Review")
        assertEquals(preset, json.decodeFromString<TeamPresetDto>(json.encodeToString(preset)))
        val update = TeamEditDto(3L, strategy = "supervised")
        assertEquals("""{"expectedRevision":3,"strategy":"supervised"}""", json.encodeToString(update))
    }

    @Test
    fun readsArtifactVersionsAndResultReferences() {
        val board =
            json.decodeFromString<AgentTeam>(
                """
                {"rootRunId":"R","revision":4,"sequence":4,"objective":"QA","roles":[],"status":"active","strategy":"hybrid",
                 "tasks":[{"key":"T","role":"A","revision":3,"state":"review","instructions":"Run","acceptance":"Check","dependsOn":[],
                 "expectedResult":"Report",
                 "findings":[{"key":"summary","text":"Complete","artifactVersions":[{"key":"report","version":2}]}],
                 "attempts":[{"attempt":1,"subagentId":"S","childRunId":"C","status":"completed","resultTruncated":true,
                 "resultRef":"/runs/C/result","role":"A","acceptance":"Old","requirements":{"requiredFindings":["summary"]}}]}],
                 "artifacts":[{"key":"report","version":2,"taskKey":"T","childRunId":"C","title":"Tests","text":"OK","createdAt":"now"}]}
                """.trimIndent(),
            )
        val attempt =
            board.tasks
                .single()
                .attempts
                .single()
        assertEquals(listOf("summary"), attempt.requirements?.requiredFindings)
        assertEquals("/runs/C/result", attempt.resultRef)
        val task = board.tasks.single()
        assertEquals("Report", task.expectedResult)
        val ref =
            task.findings
                .single()
                .artifactVersions
                .single()
        assertEquals("report", ref.key)
        assertEquals(board.artifacts.single().version, ref.version)
    }
}
