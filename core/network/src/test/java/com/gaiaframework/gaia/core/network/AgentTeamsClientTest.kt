package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.model.AgentTeamFinding
import com.gaiaframework.gaia.core.model.AgentTeamInput
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.network.dto.TeamAssignmentDto
import com.gaiaframework.gaia.core.network.dto.TeamDecisionDto
import com.gaiaframework.gaia.core.network.dto.TeamPlanDto
import com.gaiaframework.gaia.core.network.dto.delegationDto
import com.gaiaframework.gaia.core.network.voice.LiveVoiceConfigureOptions
import com.gaiaframework.gaia.core.network.voice.LiveVoiceProtocol
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class AgentTeamsClientTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun replayDisposablePreviewResponses() {
        val fixture = System.getenv("GAIA_ANDROID_TEAM_FIXTURE")
        org.junit.Assume.assumeTrue("Supply responses from a disposable provider run", fixture != null)
        val samples = json.parseToJsonElement(java.io.File(checkNotNull(fixture)).readText()).jsonArray
        assertTrue(samples.isNotEmpty())
        samples.forEach { sample ->
            val values = sample.jsonObject
            val board =
                json.decodeFromJsonElement(
                    com.gaiaframework.gaia.core.model.AgentTeam
                        .serializer(),
                    values.getValue("board"),
                )
            val task =
                json.decodeFromJsonElement(
                    com.gaiaframework.gaia.core.model.AgentTeamTask
                        .serializer(),
                    values.getValue("task"),
                )
            val page =
                json.decodeFromJsonElement(
                    com.gaiaframework.gaia.core.model.AgentTeamEvents
                        .serializer(),
                    values.getValue("events"),
                )
            assertEquals(board.tasks.first(), task)
            assertEquals(board.sequence, page.items.last().sequence)
            assertEquals("accepted", task.state)
        }
    }

    @Test
    fun optInIsSeparateFromStandardDelegation() {
        assertEquals("""{"enabled":true}""", json.encodeToString(delegationDto(true, null)))
        assertEquals("""{"enabled":false}""", json.encodeToString(delegationDto(false, TeamChoice())))
        assertEquals("""{"enabled":true,"mode":"team","teamId":"qa"}""", json.encodeToString(delegationDto(true, TeamChoice("qa"))))

        fun configure(
            children: Boolean,
            teams: Boolean,
        ) = LiveVoiceProtocol(json).configure(
            "model",
            "chat",
            null,
            null,
            LiveVoiceConfigureOptions(supportsSubagents = children, supportsAgentTeams = teams),
        )
        assertFalse(configure(true, false).contains("agentTeams"))
        assertFalse(configure(false, true).contains("agentTeams"))
        assertTrue(configure(true, true).contains("agentTeams"))
    }

    @Test
    fun capabilitiesAndFirstTaskMatchThePlanContract() =
        runBlocking {
            MockWebServer().use { server ->
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/v1/"))
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(AgentTeamsClient::class.java)
                val limits = """{"maxTasks":4,"maxDependencies":6,"maxAttempts":3,"messaging":true,"maxNotes":8}"""
                server.enqueue(MockResponse().setBody("""{"enabled":true,"messaging":true,"limits":$limits,"presets":[]}"""))
                assertEquals(4, api.catalog().limits?.maxTasks)
                assertEquals("/v1/agent-teams", server.takeRequest().path)
                val role = AgentTeamRole("manual_qa", "Investigator")
                val task = AgentTeamTaskSpec("T1", role.key, "Find the smallest sample", "Attach it", emptyList(), true)
                val board = """{"rootRunId":"root","revision":1,"sequence":1,"status":"active","objective":"Test","tasks":[],"roles":[]}"""
                server.enqueue(MockResponse().setBody(board))
                api.plan("root", "first", TeamPlanDto("Test", listOf(role), listOf(task)))
                val request = server.takeRequest()
                assertEquals("POST", request.method)
                assertEquals("/v1/runs/root/team", request.path)
                assertEquals("first", request.getHeader("Idempotency-Key"))
                val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
                val tasks = body.getValue("tasks").jsonArray
                val roles = body.getValue("roles").jsonArray
                val assignment = tasks.single().jsonObject
                assertEquals(role.key, assignment.getValue("role").jsonPrimitive.content)
                assertEquals("true", assignment.getValue("allowMessages").jsonPrimitive.content)
                assertFalse(roles.single().jsonObject.containsKey("subagentId"))
                val linked =
                    """
                    {"kind":"assigned","actor":"lead","taskKey":"T1","sequence":1,"revision":1,
                     "createdAt":"now","childRunId":"child","attempt":2}
                    """.trimIndent()
                server.enqueue(MockResponse().setBody("""{"items":[$linked]}"""))
                val loaded = api.events("root", 0).items.single()
                assertEquals("child", loaded.childRunId)
                assertEquals(2, loaded.attempt)
            }
        }

    @Test
    fun commandsKeepAttemptIdentityFindingsAndReplayKey() =
        runBlocking {
            MockWebServer().use { server ->
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/v1/"))
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(AgentTeamsClient::class.java)
                server.enqueue(MockResponse().setBody("""{"key":"A","revision":2,"attempt":1,"childRunId":"r","subagentId":"s"}"""))
                val receipt = api.assign("root", "A", "assign", TeamAssignmentDto(1, 1, listOf(AgentTeamInput("B", 4, "sample"))))
                assertEquals("r", receipt.childRunId)
                val assign = server.takeRequest()
                assertEquals("/v1/runs/root/team/tasks/A/attempts", assign.path)
                assertTrue(assign.body.readUtf8().contains("sample"))
                val board = """{"rootRunId":"root","revision":5,"sequence":7,"status":"active","objective":"Test","tasks":[],"roles":[]}"""
                server.enqueue(MockResponse().setBody(board))
                val request = TeamDecisionDto(3, "accept", "Verified", 1, "r", listOf(AgentTeamFinding("test", "Passed")))
                assertEquals(7L, api.decide("root", "A", "review-key", request).sequence)
                val decision = server.takeRequest()
                assertEquals("review-key", decision.getHeader("Idempotency-Key"))
                assertEquals("/v1/runs/root/team/tasks/A/decisions", decision.path)
                val body = json.parseToJsonElement(decision.body.readUtf8()).jsonObject
                assertEquals("3", body.getValue("expectedTaskRevision").jsonPrimitive.content)
                assertEquals("r", body.getValue("childRunId").jsonPrimitive.content)
                server.enqueue(MockResponse().setBody("""{"items":[],"nextCursor":55}"""))
                assertEquals(55L, api.events("root", 5).nextCursor)
                assertEquals("/v1/runs/root/team/events?after=5&limit=50", server.takeRequest().path)
            }
        }
}
