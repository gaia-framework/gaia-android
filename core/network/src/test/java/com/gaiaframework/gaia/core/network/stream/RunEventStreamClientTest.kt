package com.gaiaframework.gaia.core.network.stream

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.di.NetworkProviders
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class RunEventStreamClientTest {
    @Test fun `event boundaries reset optional fields and ignore incomplete messages`() =
        runBlocking {
            MockWebServer().use { server ->
                val stream =
                    "id: 1\ndata: ignored\n\n" +
                        ": ping\nevent: delta\nid: 2\ndata: {\ndata: \"part\": 1}\n\n" +
                        "event: done\nid: invalid\n\nevent: unfinished\n"
                server.enqueue(MockResponse().setChunkedBody(stream, 3))
                val events = withTimeout(5_000) { client(server).events("existing-run", null).toList() }
                assertEquals(listOf("delta", "done"), events.map { it.name })
                assertEquals(listOf(2L, null), events.map { it.sequence })
                assertEquals(Json.parseToJsonElement("{\"part\":1}"), events.first().payload)
                assertEquals(null, events.last().payload)
            }
        }

    @Test fun `event stream survives quiet work beyond the ordinary API timeout`() =
        runBlocking {
            MockWebServer().use { server ->
                val ordinary = OkHttpClient.Builder().callTimeout(1, TimeUnit.SECONDS).build()
                val streaming = NetworkProviders.runEventHttpClient(ordinary)
                assertEquals(10_000, ordinary.readTimeoutMillis)
                assertEquals(1_000, ordinary.callTimeoutMillis)
                assertEquals(45_000, streaming.readTimeoutMillis)
                assertEquals(0, streaming.callTimeoutMillis)
                assertEquals(ordinary.connectTimeoutMillis, streaming.connectTimeoutMillis)
                server.enqueue(
                    MockResponse()
                        .setBody(": keep-alive\n\nevent: run.completed\nid: 9\ndata: {}\n\n")
                        .setBodyDelay(11, TimeUnit.SECONDS),
                )
                val events = withTimeout(20_000) { client(server, httpClient = streaming).events("existing-run", 8).toList() }
                assertEquals(listOf(9L), events.map { it.sequence })
                assertEquals(1, server.requestCount)
                assertEquals("GET", server.takeRequest().method)
            }
        }

    @Test fun `read timeout reaches collector as a recoverable failure instead of escaping the reader coroutine`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setChunkedBody("event: run.pending\ndata: {}\n\n", 1).setBodyDelay(1, TimeUnit.SECONDS))
                val error =
                    runCatching {
                        withTimeout(
                            3_000,
                        ) { client(server, 100).events("existing-run", null).toList() }
                    }.exceptionOrNull()
                assertTrue(error is IOException)
                assertEquals("Run event stream was interrupted. Reopen the conversation to resume.", error?.message)
                assertEquals(1, server.requestCount)
            }
        }

    @Test fun `clean stream completion retains event sequence without resubmitting a run`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("event: run.completed\nid: 7\ndata: {}\n\n"))
                val events = withTimeout(3_000) { client(server).events("existing-run", 6).toList() }
                assertEquals(1, events.size)
                assertEquals(7L, events.single().sequence)
                val request = server.takeRequest()
                assertEquals("GET", request.method)
                assertEquals("/api/v1/runs/existing-run/events?after=6", request.path)
            }
        }

    @Test fun `collector cancellation closes an idle stream without retry or uncaught reader failure`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
                val stream = client(server)
                val reader = launch(start = CoroutineStart.UNDISPATCHED) { stream.events("existing-run", null).toList() }
                assertNotNull(withContext(Dispatchers.IO) { server.takeRequest(3, TimeUnit.SECONDS) })
                reader.cancelAndJoin()
                assertTrue(reader.isCancelled)
                assertEquals(1, server.requestCount)
            }
        }

    private fun client(
        server: MockWebServer,
        readTimeoutMillis: Long = 2_000,
        httpClient: OkHttpClient = OkHttpClient.Builder().readTimeout(readTimeoutMillis, TimeUnit.MILLISECONDS).build(),
    ): RunEventStreamClient {
        val sessions = mockk<SessionManager>()
        coEvery { sessions.accessToken() } returns "fixture"
        val configuration =
            EnvironmentConfiguration(
                "test",
                server.url("/api/v1/").toString(),
                "https://chat.example.test/",
                "gaia-android",
                "https://chat.example.test/oauth/native/android/callback",
                "https://chat.example.test/account-access/native/android/callback",
                "https://chat.example.test/integrations/native/android/callback",
            )
        return RunEventStreamClient(
            httpClient,
            configuration,
            Json,
            sessions,
        )
    }
}
