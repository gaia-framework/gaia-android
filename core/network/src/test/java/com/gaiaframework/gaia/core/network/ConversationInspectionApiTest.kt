package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.di.NetworkProviders
import com.gaiaframework.gaia.core.network.dto.ExperienceBatchDto
import com.gaiaframework.gaia.core.network.dto.ExperienceCoverageDto
import com.gaiaframework.gaia.core.network.dto.ExperienceSampleDto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class ConversationInspectionApiTest {
    @Test
    fun pagesEncodeOpaqueCursorsAndRetainUnknownVersusZero() =
        withApi { server, api ->
            val page =
                """
                {"conversationId":"chat","turns":[{"runId":"r","status":"completed","createdAt":"2026-01-01T00:00:00Z",
                  "inputContextTokens":185,"historyMessages":4,
                  "usage":{"inputTokens":0},"versions":{"agent":"a","settings":"s"},"toolCalls":0,"childRuns":1}],
                  "usage":{"inputTokens":12,"estimatedCostMicroUnits":300},"childUsage":{"inputTokens":12},
                  "models":[{"usage":{"inputTokens":12}}],"toolCalls":0,"childRuns":1,"modelSwitches":0,
                  "partial":true,"nextBefore":"a+b"}
                """.trimIndent()
            server.enqueue(MockResponse().setBody(page))
            val result = api.inspectConversation("chat", null)
            val turn = result.turns.single()
            assertEquals(185L, turn.inputContextTokens)
            assertEquals(4L, turn.historyMessages)
            assertEquals("/api/v1/runs/conversations/chat/inspection", server.takeRequest().path)
            assertEquals(
                0L,
                result.turns
                    .single()
                    .usage.inputTokens,
            )
            assertNull(
                result.turns
                    .single()
                    .usage.outputTokens,
            )
            assertEquals(300L, result.usage.estimatedCostMicroUnits)
            assertNull(result.usage.reportedCostMicroUnits)
            assertEquals(
                "s",
                result.turns
                    .single()
                    .versions
                    ?.settings,
            )
            server.enqueue(MockResponse().setBody(page))
            api.inspectConversation("chat", result.nextBefore)
            assertEquals("/api/v1/runs/conversations/chat/inspection?before=a%2Bb", server.takeRequest().path)
        }

    @Test
    fun coverageCanArriveBeforeSamplesAndIsOmittedForOlderServers() =
        withApi { server, api ->
            server.enqueue(MockResponse().setBody("""{"inspectionEnabled":true,"sampleRate":1}"""))
            val config = api.experienceConfiguration()
            server.takeRequest()
            assertFalse(config.conversationInspectionEnabled)
            assertFalse(config.coverageEnabled)

            suspend fun send(
                payload: ExperienceBatchDto,
                expected: String,
            ) {
                server.enqueue(MockResponse().setResponseCode(204))
                api.reportExperience(payload)
                val request = server.takeRequest()
                assertEquals("/api/v1/runs/experience", request.path)
                assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(request.body.readUtf8()))
            }
            val stage = "first_text"
            val counts = listOf(ExperienceCoverageDto(stage, "started", 1))
            val samples = listOf(ExperienceSampleDto(stage, 2))
            send(
                ExperienceBatchDto("android", emptyList(), counts),
                """{"platform":"android","samples":[],"coverage":[{"stage":"first_text","outcome":"started","count":1}]}""",
            )
            send(
                ExperienceBatchDto("android", samples, emptyList()),
                """{"platform":"android","samples":[{"stage":"first_text","durationMs":2}],"coverage":[]}""",
            )
            send(
                ExperienceBatchDto("android", samples),
                """{"platform":"android","samples":[{"stage":"first_text","durationMs":2}]}""",
            )
        }

    private fun withApi(block: suspend (MockWebServer, GaiaApi) -> Unit) =
        runBlocking {
            MockWebServer().use { server ->
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(NetworkProviders.json().asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(GaiaApi::class.java)
                block(server, api)
            }
        }
}
