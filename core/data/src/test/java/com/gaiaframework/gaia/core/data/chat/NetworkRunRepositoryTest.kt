package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.model.AudioUnderstandingRequest
import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.VideoUnderstandingRequest
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.stream.RunEventStreamClient
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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
    fun `run requests preserve the difference between inherited tools and an explicitly empty list`() =
        runBlocking {
            MockWebServer().use { server ->
                val runs = repository(server)
                val request = NewRun("chat", listOf(RunContent("text", "Fixture")))

                suspend fun send(run: NewRun): String? {
                    server.enqueue(MockResponse().setBody("""{"runId":"r","conversationId":"chat","status":"queued"}"""))
                    runs.create(run)
                    val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
                    return body["tools"]?.toString()
                }

                assertNull(send(request))
                assertEquals("[]", send(request.copy(tools = emptyList())))
                assertEquals("""[{"name":"web_search"}]""", send(request.copy(tools = listOf("web_search"))))
            }
        }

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

    @Test fun videoStreamsAsOneMultipartPartAndOnlyTheMediaIdEntersTheRun() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse().setBody(
                        """{"id":"video-id","type":"video","mimeType":"video/mp4","fileName":"clip.mp4",
                            "fileSize":5,"signedUrl":"unused","signedUrlExpiresAt":"","createdAt":"",
                            "updatedAt":"","status":"available","origin":"upload"}""",
                    ),
                )
                server.enqueue(MockResponse().setBody("""{"runId":"r","conversationId":"chat","status":"queued"}"""))
                val repository = repository(server)
                val source = ChatUploadSource("clip.mp4", 5L) { "bytes".byteInputStream() }
                val id = repository.uploadVideo(source, 5)
                val review = VideoUnderstandingRequest("server", "range", 0.25, 3.5)
                repository.create(NewRun("chat", listOf(RunContent("video", mediaId = id)), videoUnderstanding = review))

                val upload = server.takeRequest()
                assertEquals("/media/videos", upload.path)
                val payload = upload.body.readUtf8()
                assertEquals(1, Regex("Content-Disposition:").findAll(payload).count())
                check("name=\"video\"; filename=\"clip.mp4\"" in payload)
                check("video/mp4" in payload && "bytes" in payload)
                val create = server.takeRequest()
                assertEquals("/runs", create.path)
                assertEquals(
                    Json.parseToJsonElement(
                        """{"conversationId":"chat","content":[{"type":"video","mediaId":"video-id"}],
                            "videoUnderstanding":{"execution":"server","review":"range","startSeconds":0.25,"endSeconds":3.5}}""",
                    ),
                    Json.parseToJsonElement(create.body.readUtf8()),
                )
            }
        }

    @Test fun rejectedVideoDoesNotOpenTheSourceOrCreateARun() =
        runBlocking {
            MockWebServer().use { server ->
                val source = ChatUploadSource("clip.mp4", 6L) { error("Too large") }
                val failed = runCatching { repository(server).uploadVideo(source, 5) }
                check(failed.exceptionOrNull() is IllegalArgumentException)
                assertEquals(0, server.requestCount)
            }
        }

    @Test fun retryReusesAStableManifestAndSendsOnlyUnconfirmedParts() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("""{"uploadId":"one","missingParts":[0,1,2]}"""))
                server.enqueue(MockResponse().setResponseCode(204))
                server.enqueue(MockResponse().setResponseCode(503).setBody("internal secret"))
                server.enqueue(MockResponse().setBody("""{"uploadId":"one","missingParts":[2,1]}"""))
                repeat(2) { server.enqueue(MockResponse().setResponseCode(204)) }
                server.enqueue(
                    MockResponse().setBody(
                        """{"id":"saved","type":"audio","mimeType":"audio/wav","fileName":"clip.wav",
                            "fileSize":10,"signedUrl":"unused","signedUrlExpiresAt":"","createdAt":"",
                            "updatedAt":"","status":"available","origin":"upload"}""",
                    ),
                )
                server.enqueue(MockResponse().setBody("""{"runId":"r","conversationId":"chat","status":"queued"}"""))

                fun source() = ChatUploadSource("clip.wav", null, "audio/wav") { "abcdefghij".byteInputStream() }

                val failed = runCatching { repository(server).uploadParts(source(), 10, 4) {} }
                check(failed.isFailure && "secret" !in failed.exceptionOrNull()?.message.orEmpty())
                val progress = mutableListOf<ChatUploadProgress>()
                val runs = repository(server)
                val receipt = runs.uploadParts(source(), 10, 4, progress::add)
                assertEquals("saved", receipt.mediaId)
                assertEquals(10L, receipt.sizeBytes)
                assertEquals(listOf(4L, 8L, 10L), progress.filterNot { it.hashing }.map { it.processedBytes })
                val range = AudioUnderstandingRequest(0.5, 2.5)
                val content = listOf(RunContent("audio", mediaId = receipt.mediaId))
                runs.create(NewRun("chat", content, audioUnderstanding = range, fastMode = true))

                val manifest = server.takeRequest()
                assertEquals("POST", manifest.method)
                assertEquals("/media/uploads", manifest.path)
                val initial = manifest.body.readUtf8()
                assertEquals(
                    Json.parseToJsonElement(
                        """{"fileName":"clip.wav","mimeType":"audio/wav","size":10,
                            "partHashes":[
                                "88d4266fd4e6338d13b845fcf289579d209c897823b9217da3e161936f031589",
                                "e5e088a0b66163a0a26a5e053d2a4496dc16ab6e0e3dd1adf2d16aa84a078c9d",
                                "c9df9c3f2963b19b9b95f58c4d33b053fa9f8586dd6ee04126e52a868f882108"
                            ]}""",
                    ),
                    Json.parseToJsonElement(initial),
                )
                assertPart(server, 0, "abcd")
                assertPart(server, 1, "efgh")
                assertEquals(initial, server.takeRequest().body.readUtf8())
                assertPart(server, 1, "efgh")
                assertPart(server, 2, "ij")
                val complete = server.takeRequest()
                assertEquals("/media/uploads/one/complete", complete.path)
                assertEquals("{}", complete.body.readUtf8())
                assertEquals(
                    Json.parseToJsonElement(
                        """{"conversationId":"chat","content":[{"type":"audio","mediaId":"saved"}],"fastMode":true,
                            "audioUnderstanding":{"review":"range","startSeconds":0.5,"endSeconds":2.5}}""",
                    ),
                    Json.parseToJsonElement(server.takeRequest().body.readUtf8()),
                )
            }
        }

    private fun assertPart(
        server: MockWebServer,
        index: Int,
        content: String,
    ) {
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/media/uploads/one/parts/$index", request.path)
        assertEquals("application/octet-stream", request.getHeader("Content-Type"))
        assertEquals(content, request.body.readUtf8())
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
