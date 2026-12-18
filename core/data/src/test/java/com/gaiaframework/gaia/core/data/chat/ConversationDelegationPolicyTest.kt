package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.ChatDefaults
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.WorkUpdates
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class ConversationDelegationPolicyTest {
    @Test
    fun `saved conversation overrides decide delegation without reading the assistant`() =
        runBlocking {
            MockWebServer().use { server ->
                val repository = repository(server)
                for (enabled in listOf(false, true)) {
                    server.enqueue(
                        MockResponse().setBody(
                            """{"id":"chat","title":"Chat","model":"model","assistantId":"assistant","delegation":{"enabled":$enabled}}""",
                        ),
                    )
                    assertEquals(enabled, repository.effectiveDelegationEnabled("chat"))
                    assertEquals("/api/v1/conversations/chat", server.takeRequest().path)
                }
                assertEquals(2, server.requestCount)
            }
        }

    @Test
    fun `omitted conversation override resolves canonical assistant permission`() =
        runBlocking {
            for (enabled in listOf(true, false)) {
                MockWebServer().use { server ->
                    server.enqueue(
                        MockResponse().setBody(
                            """{"id":"chat","title":"Chat","model":"model","assistantId":"assistant"}""",
                        ),
                    )
                    server.enqueue(
                        MockResponse().setBody(
                            """{"assistant":{"id":"assistant","name":"Assistant","delegation":{"enabled":$enabled}}}""",
                        ),
                    )
                    assertEquals(enabled, repository(server).effectiveDelegationEnabled("chat"))
                    assertEquals("/api/v1/conversations/chat", server.takeRequest().path)
                    assertEquals("/api/v1/assistants/assistant", server.takeRequest().path)
                }
            }
        }

    @Test
    fun `unknown or mismatched saved authority cannot enable delegation`() =
        runBlocking {
            MockWebServer().use { server ->
                val repository = repository(server)
                server.enqueue(
                    MockResponse().setBody(
                        """{"id":"other","title":"Chat","model":"model","delegation":{"enabled":true}}""",
                    ),
                )
                assertTrue(runCatching { repository.effectiveDelegationEnabled("chat") }.isFailure)
                server.takeRequest()
                server.enqueue(
                    MockResponse().setBody(
                        """{"id":"chat","title":"Chat","model":"model","assistantId":"assistant"}""",
                    ),
                )
                server.enqueue(
                    MockResponse().setBody(
                        """{"assistant":{"id":"foreign","name":"Assistant","delegation":{"enabled":true}}}""",
                    ),
                )
                assertTrue(runCatching { repository.effectiveDelegationEnabled("chat") }.isFailure)
                server.takeRequest()
                server.takeRequest()
                server.enqueue(
                    MockResponse().setBody(
                        """{"id":"chat","title":"Chat","model":"model","assistantId":"assistant"}""",
                    ),
                )
                server.enqueue(MockResponse().setResponseCode(503))
                assertTrue(runCatching { repository.effectiveDelegationEnabled("chat") }.isFailure)
            }
        }

    @Test fun legacyAndCurrentChatDefaultsExposeOnlyAdvertisedCapabilities() =
        runBlocking {
            MockWebServer().use { server ->
                val client = repository(server)
                server.enqueue(MockResponse().setBody("""{"fresh":true}"""))
                assertEquals(ChatDefaults(true, false), client.chatDefaults())
                assertEquals("/api/v1/memories/chat-default", server.takeRequest().path)
                server.enqueue(MockResponse().setBody("""{"fresh":false,"workUpdatesSupported":true}"""))
                assertEquals(ChatDefaults(false, true), client.chatDefaults())
                assertEquals("GET", server.takeRequest().method)
            }
        }

    @Test fun workUpdatesAreOptionalAndChangeIndependentlyFromFresh() =
        runBlocking {
            MockWebServer().use { server ->
                val client = repository(server)
                val old = """{"id":"c","title":"Chat","model":"model","fresh":false}"""
                val quiet = """{"id":"c","title":"Chat","model":"model","fresh":false,"workUpdates":"on_request"}"""
                server.enqueue(MockResponse().setBody(old))
                assertEquals(null, client.create(NewConversation("Chat", "model")).workUpdates)
                assertTrue(
                    !server
                        .takeRequest()
                        .body
                        .readUtf8()
                        .contains("workUpdates"),
                )
                server.enqueue(MockResponse().setBody(quiet))
                val result = client.create(NewConversation("Chat", "model", workUpdates = WorkUpdates.OnRequest))
                assertEquals(WorkUpdates.OnRequest, result.workUpdates)
                assertTrue(
                    server
                        .takeRequest()
                        .body
                        .readUtf8()
                        .contains("on_request"),
                )
                server.enqueue(MockResponse().setResponseCode(204))
                client.updateWorkUpdates("c", WorkUpdates.Inherit)
                val write = server.takeRequest()
                assertEquals("PUT", write.method)
                assertEquals("/api/v1/conversations/c", write.path)
                assertEquals("""{"workUpdates":"inherit"}""", write.body.readUtf8())
            }
        }

    private fun repository(server: MockWebServer): NetworkConversationRepository {
        val retrofit =
            Retrofit
                .Builder()
                .baseUrl(server.url("/api/v1/"))
                .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
                .build()
        return NetworkConversationRepository(retrofit.create(GaiaApi::class.java), retrofit.create(AssistantApi::class.java))
    }
}
