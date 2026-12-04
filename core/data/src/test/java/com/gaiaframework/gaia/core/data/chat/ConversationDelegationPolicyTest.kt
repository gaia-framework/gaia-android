package com.gaiaframework.gaia.core.data.chat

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
