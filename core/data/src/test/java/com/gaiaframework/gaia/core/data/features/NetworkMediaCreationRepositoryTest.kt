package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.GenerationRequest
import com.gaiaframework.gaia.core.model.LayerDocumentRequest
import com.gaiaframework.gaia.core.network.MediaCreationApi
import io.mockk.mockk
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

class NetworkMediaCreationRepositoryTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val catalog = """
        {"defaultModel":"fixture/music","models":[{"id":"fixture/alternate"},{"id":"fixture/music","type":"music","provider":"fixture","providerModel":"music",
        "capabilities":{"formats":["mp3","wav"],"editing":true,"audioReference":true,
        "minReferenceSeconds":3,"maxReferenceSeconds":307,"uploadPartBytes":8388608,"maxReferenceBytes":67108864}}]}
    """
    private val result = """
        {"media":[{"id":"track","type":"audio","status":"ready","origin":"generated","mimeType":"audio/mpeg",
        "fileName":"track.mp3","fileSize":12,"signedUrl":"","signedUrlExpiresAt":"","createdAt":"","updatedAt":"",
        "generationModel":"fixture/music","metadata":{"music":true,"editable":true,"songText":"Hello"}}],
        "completionNotified":true}
    """

    @Test fun layerRequestsKeepDesignTextOriginalAndSavedDocumentsSeparate() =
        runBlocking {
            MockWebServer().use { server ->
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(MediaCreationApi::class.java)
                val repository = NetworkMediaCreationRepository(api, mockk())
                val model = """{"id":"fixture/design","capabilities":{"layerization":"design"}}"""
                server.enqueue(MockResponse().setBody("""{"models":[$model]}"""))
                val design = repository.models("image").single()
                assertEquals("design", design.capabilities.layerization)
                assertEquals("/api/v1/models?type=image", server.takeRequest().path)
                val requests =
                    mapOf(
                        LayerDocumentRequest("a") to """{"sourceMediaId":"a"}""",
                        LayerDocumentRequest("a", "fixture/text") to """{"sourceMediaId":"a","model":"fixture/text"}""",
                        LayerDocumentRequest("a", design.id, "sun", false) to
                            """{"sourceMediaId":"a","model":"fixture/design","prompt":"sun","editableText":false}""",
                        LayerDocumentRequest("a", layerDocumentId = "saved") to """{"sourceMediaId":"a","layerDocumentId":"saved"}""",
                    )
                for ((request, body) in requests) {
                    server.enqueue(MockResponse().setBody("""{"svg":"<svg />"}"""))
                    assertEquals("<svg />", repository.layerDocument(request))
                    val posted = server.takeRequest()
                    assertEquals("POST", posted.method)
                    assertEquals("/api/v1/images/layer-documents", posted.path)
                    assertEquals(json.parseToJsonElement(body), json.parseToJsonElement(posted.body.readUtf8()))
                }
            }
        }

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
                val repository = NetworkMediaCreationRepository(api, mockk())
                for (kind in listOf("image", "video")) {
                    server.enqueue(MockResponse().setBody("""{"models":[]}"""))
                    repository.models(kind)
                    assertEquals("/api/v1/models?type=$kind", server.takeRequest().path)
                }

                server.enqueue(MockResponse().setBody(catalog))
                val models = repository.models("music")
                val discovery = server.takeRequest()
                assertEquals("GET", discovery.method)
                assertEquals("/api/v1/music/models", discovery.path)
                assertEquals(listOf("fixture/music", "fixture/alternate"), models.map { it.id })
                val model = models.first()
                assertEquals(listOf("mp3", "wav"), model.capabilities.formats)
                assertEquals(8388608, model.capabilities.uploadPartBytes)
                assertEquals(67108864L, model.capabilities.maxReferenceBytes)
                server.enqueue(MockResponse().setBody(result))
                val request = GenerationRequest(model.id, "Piano", format = "mp3", referenceMediaId = "instrumental")
                val saved = repository.generate("music", request).single()
                assertEquals("track", saved.id)
                assertEquals("Hello", saved.songText)
                val posted = server.takeRequest()
                assertEquals("POST", posted.method)
                assertEquals("/api/v1/music?delivery=library", posted.path)
                val keys = json.parseToJsonElement(posted.body.readUtf8()).jsonObject.keys
                assertEquals(setOf("model", "prompt", "format", "referenceMediaId"), keys)
            }
        }
}
