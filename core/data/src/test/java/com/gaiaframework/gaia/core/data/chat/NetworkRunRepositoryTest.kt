package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.stream.RunEventStreamClient
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class NetworkRunRepositoryTest {
    @Test
    fun `conversation lookup is bounded and skips terminal foreign blank and unsupported runs`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse().setHeader("content-type", "application/json").setBody(
                        """{"runs":[
                        {"id":"newer","conversationId":"one","status":"completed"},
                        {"id":"foreign","conversationId":"other","status":"running"},
                        {"id":" ","conversationId":"one","status":"running"},
                        {"id":"unknown","conversationId":"one","status":"future"},
                        {"id":"pending","conversationId":"one","status":"running"}] }""",
                    ),
                )
                assertEquals("pending", repository(server).pendingRunId("one"))
                assertEquals("/runs?conversationId=one&limit=10&activeOnly=true", server.takeRequest().path)
                assertEquals(1, server.requestCount)
            }
        }

    @Test
    fun `older paused approval remains discoverable after ten newer terminal runs`() =
        runBlocking {
            MockWebServer().use { server ->
                val newer = (1..10).map { """{"id":"terminal-$it","conversationId":"one","status":"completed"}""" }
                val pending = """{"id":"older-pending","conversationId":"one","status":"running","statusDetail":"waiting_for_approval"}"""
                server.dispatcher =
                    object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest): MockResponse {
                            val records = if (request.requestUrl?.queryParameter("activeOnly") == "true") listOf(pending) else newer
                            return MockResponse().setHeader("content-type", "application/json").setBody(
                                """{"runs":[${records.joinToString(",")}]}""",
                            )
                        }
                    }

                assertEquals("older-pending", repository(server).pendingRunId("one"))
                assertEquals(1, server.requestCount)
            }
        }

    @Test
    fun `queued and approval waiting runs are eligible while terminal only conversations have none`() =
        runBlocking {
            MockWebServer().use { server ->
                val repository = repository(server)
                for (status in listOf("queued", "waiting_for_approval", "failed", "cancelled")) {
                    server.enqueue(
                        MockResponse().setHeader("content-type", "application/json").setBody(
                            """{"runs":[{"id":"pending","conversationId":"one","status":"$status"}]}""",
                        ),
                    )
                    val expected = "pending".takeIf { status in setOf("queued", "waiting_for_approval") }
                    assertEquals(expected, repository.pendingRunId("one"))
                }
                server.enqueue(MockResponse().setHeader("content-type", "application/json").setBody("""{"runs":[]}"""))
                assertNull(repository.pendingRunId("one"))
            }
        }

    @Test
    fun `budget pause is preserved by a single read of the saved run`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse().setBody(
                        """{"runId":"r","conversationId":"c","status":"running","statusDetail":"waiting_for_budget","latestSequence":3}""",
                    ),
                )
                assertEquals("waiting_for_budget", repository(server).recovery("r").run.statusDetail)
                assertEquals("GET", server.takeRequest().method)
                assertEquals(1, server.requestCount)
            }
        }

    @Test fun `painted run uploads the mask separately binds the first source and never sends mask bytes as chat input`() =
        runBlocking {
            MockWebServer().use { server ->
                val image =
                    com.gaiaframework.gaia.core.model
                        .RunContent("image", mediaId = "source")
                val draft =
                    com.gaiaframework.gaia.core.model
                        .PaintedImageDraft("source", "editor", byteArrayOf(1, 2, 3), emptyList())
                val request =
                    com.gaiaframework.gaia.core.model
                        .NewRun("chat", listOf(image), paintedDraft = draft)
                server.enqueue(MockResponse().setBody("""{"mediaId":"mask"}"""))
                server.enqueue(MockResponse().setBody("""{"runId":"r","conversationId":"chat","status":"queued"}"""))
                val run = repository(server).create(request)
                assertEquals("mask", run.triggerEditMaskMediaId)
                val upload = server.takeRequest()
                assertEquals("/images/edits/masks", upload.path)
                assertEquals(
                    Json.parseToJsonElement("""{"maskSourceMediaId":"source","dataUrl":"data:image/png;base64,AQID"}"""),
                    Json.parseToJsonElement(upload.body.readUtf8()),
                )
                val create = server.takeRequest()
                assertEquals("/runs", create.path)
                assertEquals(
                    Json.parseToJsonElement(
                        """{"conversationId":"chat","content":[{"type":"image","mediaId":"source"}],
                            "imageEditSelection":{"model":"editor","maskMediaId":"mask","maskSourceMediaId":"source"}}""",
                    ),
                    Json.parseToJsonElement(create.body.readUtf8()),
                )
                server.enqueue(MockResponse().setResponseCode(422))
                check(runCatching { repository(server).create(request) }.isFailure)
                assertEquals(3, server.requestCount)
            }
        }

    private fun repository(server: MockWebServer): NetworkRunRepository {
        val api =
            Retrofit
                .Builder()
                .baseUrl(server.url("/"))
                .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(GaiaApi::class.java)
        return NetworkRunRepository(
            api,
            mockk<RunEventStreamClient>(),
            mockk<RunRecoveryStore>(relaxed = true),
            mockk<RunRecoveryScheduler>(relaxed = true),
        )
    }
}
