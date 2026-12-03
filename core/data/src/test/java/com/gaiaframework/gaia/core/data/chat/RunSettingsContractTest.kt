package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunPolicyExtension
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.network.GaiaApi
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class RunSettingsContractTest {
    @Test fun `shared budget extension and explicit resume use separate owned Run routes`() =
        runBlocking {
            MockWebServer().use { server ->
                val json =
                    Json {
                        explicitNulls = false
                        ignoreUnknownKeys = true
                    }
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(GaiaApi::class.java)
                val store = mockk<RunRecoveryStore>(relaxed = true)
                val scheduler = mockk<RunRecoveryScheduler>(relaxed = true)
                val repository = NetworkRunRepository(api, mockk(), store, scheduler)
                server.enqueue(
                    MockResponse().setBody("""{"rootRunId":"root","revision":8,"limits":{"maxRequests":null},"unknownCostRequests":1}"""),
                )
                val budget =
                    repository.extendSharedBudget(
                        "run/id",
                        RunPolicyExtension(
                            "same-budget-operation",
                            7,
                            JsonObject(
                                mapOf(
                                    "maxRequests" to JsonNull,
                                ),
                            ),
                        ),
                    )
                assertEquals("8", budget["revision"].toString())
                val extension = server.takeRequest()
                assertEquals("/api/v1/runs/run%2Fid/budget/extend", extension.path)
                assertEquals(JsonNull, json.parseToJsonElement(extension.body.readUtf8()).jsonObject["limits"]!!.jsonObject["maxRequests"])
                assertEquals(1, server.requestCount)
                coVerify(exactly = 0) { scheduler.schedule() }
                server.enqueue(MockResponse().setResponseCode(202).setBody("""{"runId":"run/id","status":"queued"}"""))
                server.enqueue(MockResponse().setBody("""{"id":"run/id","conversationId":"chat","status":"queued"}"""))
                assertEquals(RunStatus.QUEUED, repository.resume("run/id").status)
                assertEquals("/api/v1/runs/run%2Fid/resume", server.takeRequest().path)
                assertEquals("/api/v1/runs/run%2Fid", server.takeRequest().path)
                coVerify(exactly = 1) { store.setPendingRunId("run/id") }
                coVerify(exactly = 1) { scheduler.schedule() }
            }
        }

    @Test fun `execution status and policy extension retain revision null and operation identity without auto resume`() =
        runBlocking {
            MockWebServer().use { server ->
                val json =
                    Json {
                        explicitNulls = false
                        ignoreUnknownKeys = true
                    }
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(GaiaApi::class.java)
                val repository = NetworkRunRepository(api, mockk(), mockk(relaxed = true), mockk(relaxed = true))
                server.enqueue(
                    MockResponse().setBody(
                        """
                        {"runId":"run/id","consumedToolRounds":10,"compactions":0,"recoveryRequired":false,"budgetRequired":true,
                         "policyRevision":3,"uncertainToolCallIds":[],"settings":{"version":1,"durable":true,"budget":{"maxRequests":null}}}
                        """.trimIndent(),
                    ),
                )
                val status = repository.executionStatus("run/id")
                assertEquals(10L, status.consumedToolRounds)
                assertEquals(3L, status.policyRevision)
                assertEquals(true, status.budgetRequired)
                assertEquals("/api/v1/runs/run%2Fid/execution", server.takeRequest().path)
                val extension = RunPolicyExtension("same-operation", 3, JsonObject(mapOf("maxToolCallRounds" to JsonNull)))
                repeat(2) {
                    server.enqueue(MockResponse().setBody("""{"revision":4,"settings":{"version":1,"maxToolCallRounds":null}}"""))
                    val result = repository.extendExecutionPolicy("run/id", extension)
                    assertEquals(4L, result.revision)
                    val request = server.takeRequest()
                    assertEquals("/api/v1/runs/run%2Fid/execution/extend", request.path)
                    val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
                    assertEquals(JsonNull, body["limits"]!!.jsonObject["maxToolCallRounds"])
                    assertEquals(null, body["limits"]!!.jsonObject["deadlineAt"])
                    assertEquals("\"same-operation\"", body["idempotencyKey"].toString())
                }
                assertEquals(3, server.requestCount)
            }
        }

    @Test fun `runs send complete settings and keep an explicit empty Default override`() =
        runBlocking {
            MockWebServer().use { server ->
                val json = Json { explicitNulls = false }
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(GaiaApi::class.java)
                val repository = NetworkRunRepository(api, mockk(), mockk(relaxed = true), mockk(relaxed = true))
                val configured = json.parseToJsonElement("""{"reasoningEffort":"high","maxTokens":4096}""").jsonObject
                for (settings in listOf(configured, JsonObject(emptyMap()))) {
                    server.enqueue(MockResponse().setBody("""{"runId":"owned-run","conversationId":"owned","status":"queued"}"""))
                    repository.create(NewRun("owned", listOf(RunContent("text", "Fixture")), settings = settings))
                    val sent = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
                    assertEquals(settings, sent["settings"])
                }
            }
        }
}
