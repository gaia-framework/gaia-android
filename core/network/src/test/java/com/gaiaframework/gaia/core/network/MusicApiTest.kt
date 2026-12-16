package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.model.GenerationRequest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class MusicApiTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val catalog = """
        {"models":[{"id":"fixture/music","type":"music","provider":"fixture","providerModel":"music",
        "capabilities":{"formats":["mp3","wav"],"editing":true,"audioReference":true,
        "minReferenceSeconds":3,"maxReferenceSeconds":307,"uploadPartBytes":8388608,"maxReferenceBytes":67108864}}]}
    """
    private val result = """
        {"media":[{"id":"track","type":"audio","status":"ready","origin":"generated","mimeType":"audio/mpeg",
        "fileName":"track.mp3","fileSize":12,"signedUrl":"","signedUrlExpiresAt":"","createdAt":"","updatedAt":"",
        "generationModel":"fixture/music","metadata":{"music":true,"editable":true,"songText":"Hello"}}],
        "completionNotified":true}
    """

    @Test fun libraryMusicUsesTheCatalogAndPostsOnlyRequestedOptions() =
        runBlocking {
            MockWebServer().use { server ->
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(MediaCreationApi::class.java)
                server.enqueue(MockResponse().setBody(catalog))
                val model = api.models("music").models.single()
                assertEquals("/api/v1/models?type=music", server.takeRequest().path)
                assertEquals(listOf("mp3", "wav"), model.capabilities.formats)
                assertEquals(8388608, model.capabilities.uploadPartBytes)
                assertEquals(67108864L, model.capabilities.maxReferenceBytes)
                server.enqueue(MockResponse().setBody(result))
                val request = GenerationRequest(model.id, "Piano", format = "mp3", referenceMediaId = "instrumental")
                assertEquals(
                    "track",
                    api
                        .music(request)
                        .media
                        .single()
                        .id,
                )
                val posted = server.takeRequest()
                assertEquals("POST", posted.method)
                assertEquals("/api/v1/music?delivery=library", posted.path)
                val keys = json.parseToJsonElement(posted.body.readUtf8()).jsonObject.keys
                assertEquals(setOf("model", "prompt", "format", "referenceMediaId"), keys)
            }
        }
}
