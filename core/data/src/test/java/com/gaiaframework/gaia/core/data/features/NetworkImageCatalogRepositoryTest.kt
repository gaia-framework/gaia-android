package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.ChatInputLimits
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
    @Test fun `Code actions are available to chat without appearing in ordinary tool choices`() =
        runBlocking {
            MockWebServer().use { server ->
                repeat(2) { server.enqueue(json("{}")) }
                server.enqueue(
                    json(
                        """{"tools":[{"id":"gaiaCodeChat","functions":[{"name":"start_code_task_automatic"},
                            {"name":"get_code_task_status"}]},{"id":"gaiaCodeDelegation","functions":[{"name":"prepare_code_task"}]},
                            {"id":"regular","functions":[{"name":"calculate"},{"name":"stop_code_task"},
                            {"name":"continue_code_task_automatic"}]}]}""",
                    ),
                )
                server.enqueue(json("{}"))
                val catalog = repository(server).discover()
                assertEquals(listOf("calculate"), catalog.tools.map { it.name })
                assertEquals(setOf("prepare_code_task", "start_code_task_automatic", "get_code_task_status"), catalog.codeChatFunctions)
            }
        }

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

    @Test fun `expanded model catalog supplies independent chat limits without changing legacy models`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(
                    json(
                        """{"models":[{"id":"multimedia","inputModalities":["audio","image","video"],
                            "supportsFastMode":true,"videoUnderstanding":{"allowedExecutionModes":["client","server","new"],
                            "maxHostedVideoBytes":500000000,
                            "defaultExecutionMode":"client","reviewModes":["auto","full","range","new"],"hostedFileExpirySeconds":3600},
                            "inputLimits":{"maxVideoUploadBytes":1073741824,"uploadPartBytes":8388608,
                            "maxAudioUploadBytes":268435456,"maxAudioRecordingSeconds":120,"audioSegmentSeconds":900,
                            "maxAttachments":20,"maxImages":8,"maxVideos":10,"maxAudioFiles":7,
                            "maxInlineBytes":25165824,"maxAudioDurationSeconds":7200,"maxDecodedAudioBytes":67108864,"future":2}},
                            {"id":"partial","inputLimits":{"maxVideos":2,"maxImages":-1,"maxAttachments":0}},
                            {"id":"older"}]}""",
                    ),
                )
                repeat(3) { server.enqueue(json("{}")) }
                val catalog = repository(server).discover()
                assertEquals("application/vnd.gaia.model-catalog+json, application/json;q=0.9", server.takeRequest().getHeader("Accept"))
                assertEquals(
                    ChatInputLimits(20, 8, 10, 7, 25165824, 7200, 67108864, 1073741824, 8388608, 268435456, 120, 900),
                    catalog.chatModels[0].inputLimits,
                )
                assertEquals(ChatInputLimits(maxVideos = 2), catalog.chatModels[1].inputLimits)
                assertEquals(null, catalog.chatModels[2].inputLimits)
                val options = checkNotNull(catalog.chatModels[0].videoUnderstanding)
                assertEquals(listOf("client", "server"), options.allowedExecutionModes)
                assertEquals("client", options.defaultExecutionMode)
                assertEquals(listOf("auto", "full", "range"), options.reviewModes)
                assertEquals(3600L, options.hostedFileExpirySeconds)
                assertEquals(500000000L, options.maxHostedVideoBytes)
                assertTrue(catalog.chatModels[0].supportsFastMode)
                assertFalse(catalog.chatModels[2].supportsFastMode)
                assertEquals(null, catalog.chatModels[2].videoUnderstanding)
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
