package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.network.ImageCatalogApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class NetworkImageCatalogRepositoryTest {
    @Test fun `catalog maps controls without registering image models as chat models`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(
                    json(
                        """{"models":[{"id":"chat","type":"llm","supportsTools":true},
                            {"id":"image-only","type":"image"}],"unknown":true}""",
                    ),
                )
                val image = """{"id":"flare","type":"image","supportsMask":true,"capabilities":{
                    "sizes":["auto","1024x1024"],"qualities":["low","xhigh","max"],
                    "backgrounds":["transparent"],"outputFormats":["png","webp"],
                    "outputCompression":true,"maxOutputImages":4,"customSize":{
                    "multiple":16,"maxEdge":3840,"minPixels":65536,"maxPixels":9437184,
                    "maxAspectRatio":3},"future":true}}"""
                server.enqueue(json("""{"models":[$image],"defaultModel":"not-an-image-default"}"""))
                server.enqueue(
                    json(
                        """{"tools":[{"id":"images","functions":[{"name":"edit_image"},
                            {"name":"generate_image"},{"name":"edit_image"}]}]}""",
                    ),
                )
                server.enqueue(json("""{"enabled":true,"defaultModel":"sunburst","models":[$image],"limits":{"maxInputImages":2}}"""))
                val catalog = repository(server).discover()
                assertEquals(listOf("chat"), catalog.chatModels.map { it.id })
                assertEquals("sunburst", catalog.editingDefaultModel)
                assertTrue(catalog.editingModels.single().supportsMask)
                assertEquals(2, catalog.maximumReferences)
                assertEquals(2, catalog.tools.size)
                assertFalse(catalog.discoveryFailed)
                val capabilities = checkNotNull(catalog.generationModels.single().imageCapabilities)
                assertEquals(listOf("low", "xhigh", "max"), capabilities.qualities)
                assertEquals(9437184L, capabilities.customSize?.maxPixels)
                assertTrue(capabilities.outputCompression)
            }
        }

    @Test fun `older server fails closed for editing while retaining chat models`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(json("""{"models":[{"id":"legacy"}]}"""))
                repeat(3) { server.enqueue(MockResponse().setResponseCode(404)) }
                val catalog = repository(server).discover()
                assertEquals("legacy", catalog.chatModels.single().id)
                assertTrue(catalog.discoveryFailed)
                assertFalse(catalog.editingEnabled)
                assertTrue(catalog.generationModels.isEmpty())
            }
        }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun repository(server: MockWebServer) =
        NetworkImageCatalogRepository(
            Retrofit
                .Builder()
                .baseUrl(server.url("api/v1/"))
                .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(ImageCatalogApi::class.java),
        )
}
