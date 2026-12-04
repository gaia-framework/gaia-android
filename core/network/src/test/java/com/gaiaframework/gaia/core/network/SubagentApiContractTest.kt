package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.CreateRunDto
import com.gaiaframework.gaia.core.network.dto.DelegationDto
import com.gaiaframework.gaia.core.network.dto.RunContentDto
import com.gaiaframework.gaia.core.network.dto.SpawnSubagentDto
import com.gaiaframework.gaia.core.network.dto.SubagentFollowUpDto
import com.gaiaframework.gaia.core.network.dto.UpdateDelegationDto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class SubagentApiContractTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val worker =
        """
        {"id":"child","parentRunId":"parent","rootRunId":"parent","conversationId":"private",
        "state":"open","revision":2,"latestRunId":"actual-child-run"}
        """.trimIndent()
    private val run = """{"id":"actual-child-run","conversationId":"private","status":"queued","statusDetail":"queued_subagent"}"""

    @Test
    fun `retained worker reports and targeted followup preserve Run lineage`() =
        runBlocking {
            MockWebServer().use { server ->
                val retained =
                    worker.dropLast(1) +
                        """
                        ,"parentConversationId":"chat","reports":[{"id":"report","subagentId":"child",
                        "childRunId":"turn","parentRunId":"later","sequence":1,"message":"Source checked",
                        "createdAt":"2026-10-21T12:00:00Z"}]}
                        """.trimIndent()
                enqueue(server, retained)
                val detail = api<SubagentApi>(server).get("child")
                assertEquals("parent", detail.parentRunId)
                assertEquals("chat", detail.parentConversationId)
                assertEquals("later", detail.reports.single().parentRunId)
                server.takeRequest()
                enqueue(server, run.dropLast(1) + ""","parentRunId":"later","subagentId":"child"}""")
                val request = SubagentFollowUpDto(listOf(RunContentDto("text", "Continue")), "later")
                val admitted = api<SubagentApi>(server).followUp("child", "stable-key", request)
                assertEquals("later", admitted.parentRunId)
                val body = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
                assertEquals("later", body.getValue("parentRunId").jsonPrimitive.content)
                enqueue(server, worker)
                assertEquals(emptyList<Any>(), api<SubagentApi>(server).get("child").reports)
            }
        }

    @Test
    fun `delegated parent discovery filters before the bounded Run list`() =
        runBlocking {
            MockWebServer().use { server ->
                enqueue(server, """{"runs":[]}""")
                api<GaiaApi>(server).runs("conversation", hasSubagents = true)
                val request = server.takeRequest()
                assertEquals("true", request.requestUrl?.queryParameter("hasSubagents"))
                assertEquals("100", request.requestUrl?.queryParameter("limit"))
                enqueue(server, """{"runs":[]}""")
                api<GaiaApi>(server).runs("conversation")
                assertEquals(null, server.takeRequest().requestUrl?.queryParameter("hasSubagents"))
            }
        }

    @Test
    fun `detail assignment is optional and preserves exact text beyond the list preview`() =
        runBlocking {
            MockWebServer().use { server ->
                val original = "Exact queued assignment.\n" + "Retain all instructions. ".repeat(50)
                val detail = worker.trimEnd().dropLast(1) + ",\"assignment\":" + kotlinx.serialization.json.JsonPrimitive(original) + "}"
                enqueue(server, detail)
                assertEquals(original, api<SubagentApi>(server).get("child").assignment)
                server.takeRequest()
                enqueue(server, worker)
                assertEquals(null, api<SubagentApi>(server).get("child").assignment)
            }
        }

    @Test
    fun `chat Run creation sends the conversation ID without the legacy capability header`() =
        runBlocking {
            MockWebServer().use { server ->
                enqueue(server, """{"runId":"parent","conversationId":"conversation","status":"queued"}""")
                api<GaiaApi>(server).createRun(CreateRunDto("conversation", listOf(RunContentDto("text", "Delegate research"))))
                val request = server.takeRequest()
                assertEquals("POST", request.method)
                assertEquals("/v1/runs", request.path)
                assertNull(request.getHeader("X-GAIA-Capabilities"))
                val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
                assertEquals("conversation", body.getValue("conversationId").jsonPrimitive.content)
                assertFalse(body.containsKey("delegation"))
            }
        }

    @Test
    fun `six endpoints preserve durable worker identity cursor and idempotent Run admission`() =
        runBlocking {
            MockWebServer().use { server ->
                val api = api<SubagentApi>(server)
                enqueue(server, worker)
                assertEquals(
                    "actual-child-run",
                    api.spawn("parent", "same-operation", SpawnSubagentDto("Researcher", "Research", "specialist")).latestRunId,
                )
                val spawn = server.takeRequest()
                assertEquals("POST", spawn.method)
                assertEquals("/v1/runs/parent/subagents", spawn.path)
                assertEquals("same-operation", spawn.getHeader("Idempotency-Key"))
                val body = json.parseToJsonElement(spawn.body.readUtf8()).jsonObject
                assertEquals("Research", body.getValue("task").jsonPrimitive.content)
                assertEquals("Researcher", body.getValue("name").jsonPrimitive.content)
                assertFalse(body.containsKey("tools"))

                enqueue(server, """{"subagents":[$worker],"nextCursor":"next"}""")
                assertEquals("next", api.list("parent", "cursor+1").nextCursor)
                assertEquals("cursor+1", server.takeRequest().requestUrl?.queryParameter("cursor"))
                enqueue(server, worker)
                assertEquals("private", api.get("child").conversationId)
                assertEquals("/v1/subagents/child", server.takeRequest().path)
                enqueue(server, """{"runs":[$run],"nextCursor":"later"}""")
                assertEquals(
                    "actual-child-run",
                    api
                        .runs("child")
                        .runs
                        .single()
                        .id,
                )
                assertEquals("/v1/subagents/child/runs", server.takeRequest().path)
                enqueue(server, run)
                assertEquals(
                    "actual-child-run",
                    api.followUp("child", "followup-key", SubagentFollowUpDto(listOf(RunContentDto("text", "Continue")))).id,
                )
                val followUp = server.takeRequest()
                assertEquals("POST", followUp.method)
                assertEquals("followup-key", followUp.getHeader("Idempotency-Key"))
                assertEquals("/v1/subagents/child/runs", followUp.path)
                enqueue(server, worker.replace("\"open\"", "\"closing\""), 202)
                assertEquals("closing", api.close("child").state)
                assertEquals("/v1/subagents/child/close", server.takeRequest().path)
            }
        }

    @Test
    fun `explicitly disabled delegation is serialized for both Conversation and Assistant updates`() =
        runBlocking {
            MockWebServer().use { server ->
                enqueue(server, "{}")
                api<GaiaApi>(server).updateConversationDelegation("conversation", UpdateDelegationDto(DelegationDto(false)))
                val conversation = server.takeRequest()
                assertEquals("PUT", conversation.method)
                assertEquals("/v1/conversations/conversation", conversation.path)
                assertEquals(
                    "false",
                    json
                        .parseToJsonElement(conversation.body.readUtf8())
                        .jsonObject
                        .getValue("delegation")
                        .jsonObject
                        .getValue("enabled")
                        .jsonPrimitive.content,
                )
                enqueue(server, """{"id":"assistant","name":"Helper","delegation":{"enabled":false}}""")
                assertEquals(
                    false,
                    api<AssistantApi>(server).updateDelegation("assistant", UpdateDelegationDto(DelegationDto(false))).delegation?.enabled,
                )
                val assistant = server.takeRequest()
                assertEquals("PATCH", assistant.method)
                assertEquals("/v1/assistants/assistant", assistant.path)
                assertEquals("""{"delegation":{"enabled":false}}""", assistant.body.readUtf8())
            }
        }

    private fun enqueue(
        server: MockWebServer,
        body: String,
        status: Int = 200,
    ) {
        server.enqueue(MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody(body))
    }

    private inline fun <reified T> api(server: MockWebServer): T =
        Retrofit
            .Builder()
            .baseUrl(server.url("/v1/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(T::class.java)
}
