package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.di.NetworkProviders
import com.gaiaframework.gaia.core.network.dto.RunDto
import com.gaiaframework.gaia.core.network.dto.RunFeedbackDto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class RunMetadataApiTest {
    @Test
    fun `positive feedback has only a rating and negative feedback may include a reason`() =
        runBlocking {
            MockWebServer().use { server ->
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(NetworkProviders.json().asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(GaiaApi::class.java)

                suspend fun checkRequest(
                    feedback: RunFeedbackDto,
                    expected: String,
                ) {
                    server.enqueue(MockResponse().setBody("""{"ok":true}"""))
                    api.submitRunFeedback("sample", feedback)
                    val request = server.takeRequest()
                    assertEquals("POST", request.method)
                    assertEquals("/api/v1/runs/sample/feedback", request.path)
                    assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(request.body.readUtf8()))
                }

                checkRequest(RunFeedbackDto("positive"), """{"rating":"positive"}""")
                checkRequest(RunFeedbackDto("negative"), """{"rating":"negative"}""")
                checkRequest(RunFeedbackDto("negative", "slow"), """{"rating":"negative","reason":"slow"}""")
            }
        }

    @Test fun `authorized history route retains timestamps detail and result identity in wrapped response`() =
        runBlocking {
            MockWebServer().use { server ->
                val json = Json { ignoreUnknownKeys = true }
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(GaiaApi::class.java)
                server.enqueue(
                    MockResponse().setBody(
                        """{"runs":[{"id":"run","conversationId":"chat","status":"running",
                           "createdAt":"2026-10-21T10:00:00Z","completedAt":null,
                           "origin":"watcher","watcherId":"w","watcherCheckId":"c",
                           "statusDetail":"waiting_for_workspace","resultMessageId":"result"}]}""",
                    ),
                )
                val run = api.runs("chat", limit = 200).runs.single()
                assertEquals("/api/v1/runs?conversationId=chat&limit=200", server.takeRequest().path)
                assertEquals("2026-10-21T10:00:00Z", run.createdAt)
                assertEquals("waiting_for_workspace", run.statusDetail)
                assertEquals("result", run.resultMessageId)
                assertEquals("watcher", run.origin)
                assertEquals("w", run.watcherId)
                assertEquals("c", run.watcherCheckId)
                assertNull(run.completedAt)
                server.enqueue(MockResponse().setBody("""{"id":"run","conversationId":"chat","status":"completed"}"""))
                assertNull(api.run("run").createdAt)
                assertEquals("/api/v1/runs/run", server.takeRequest().path)
                assertNull(json.decodeFromString<RunDto>("""{"id":"old","conversationId":"chat","status":"failed"}""").completedAt)
            }
        }
}
