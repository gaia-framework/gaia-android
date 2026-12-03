package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.TranscriptionAudio
import com.gaiaframework.gaia.core.model.TranscriptionOptions
import com.gaiaframework.gaia.core.network.TranscriptionApi
import io.mockk.mockk
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkTranscriptionRepositoryTest {
    private val audio = TranscriptionAudio("private name.wav", "audio/wav", byteArrayOf(1, 2, 3))
    private val options = TranscriptionOptions("provider/model", keywords = listOf("GAIA"), timestamps = true)

    @Test fun `upload uses versioned API multipart options and does not expose original file name`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("{\"text\":\"complete\"}"))
                val results = repository(server).transcribe(audio, options, false).toList()
                assertEquals("complete", results.single().text)
                val request = server.takeRequest()
                assertEquals("/api/v1/audio/speech/stt/recognize", request.path)
                val body = request.body.readUtf8()
                assertTrue(body.contains("provider/model"))
                assertTrue(body.contains("[\"GAIA\"]"))
                assertTrue(body.contains("audio.wav"))
                assertFalse(body.contains("private name"))
                assertEquals(1, server.requestCount)
            }
        }

    @Test fun `stream emits snapshots and completed replacement with segments`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse().setBody(
                        "data: {\"type\":\"transcript.delta\",\"delta\":\"draft\"}\n\n" +
                            "data: {\"type\":\"transcript.completed\",\"result\":{\"text\":\"Final\"," +
                            "\"segments\":[{\"id\":\"a\",\"text\":\"Final\",\"speaker\":\"one\"}]}}\n\n",
                    ),
                )
                val results = repository(server).transcribe(audio, options, true).toList()
                assertEquals(listOf("draft", "Final"), results.map { it.text })
                assertEquals(
                    "one",
                    results
                        .last()
                        .segments
                        .single()
                        .speaker,
                )
                assertTrue(
                    server
                        .takeRequest()
                        .body
                        .readUtf8()
                        .contains("name=\"stream\""),
                )
            }
        }

    @Test fun `connection ending after delta fails but retains emitted text without replay`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("data: {\"type\":\"transcript.delta\",\"delta\":\"kept\"}\n\n"))
                val received = mutableListOf<String>()
                val result = runCatching { repository(server).transcribe(audio, options, true).collect { received += it.text } }
                assertTrue(result.isFailure)
                assertEquals(listOf("kept"), received)
                assertEquals(1, server.requestCount)
            }
        }

    private fun repository(server: MockWebServer): NetworkTranscriptionRepository {
        val config = EnvironmentConfiguration("fixture", server.url("/api/v1/").toString(), "", "", "", "", "")
        return NetworkTranscriptionRepository(mockk<TranscriptionApi>(), OkHttpClient(), config, Json { ignoreUnknownKeys = true })
    }
}
