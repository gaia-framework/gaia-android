package com.gaiaframework.gaia.core.network

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.URI

class MemoryApiContractTest {
    private lateinit var server: MockWebServer
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun fixtureClient(endpoint: String): MemoryApi {
        check(URI(endpoint).host == "127.0.0.1")
        val token = requireNotNull(System.getenv("GAIA_MEMORY_FIXTURE_TOKEN"))
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val request =
                        chain
                            .request()
                            .newBuilder()
                            .header("Authorization", "Bearer $token")
                            .build()
                    chain.proceed(request)
                }.build()
        return Retrofit
            .Builder()
            .baseUrl(endpoint.trimEnd('/') + "/")
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(MemoryApi::class.java)
    }

    private fun enqueue(body: String) {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
    }

    private inline fun <reified T> api(): T =
        Retrofit
            .Builder()
            .baseUrl(server.url("/v1/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(T::class.java)

    @Test fun freshChatContract() =
        runBlocking {
            val live = System.getenv("GAIA_MEMORY_FIXTURE_API")
            val client =
                if (live == null) {
                    enqueue("""{"fresh":false}""")
                    enqueue("""{"fresh":true}""")
                    enqueue("""{"fresh":true}""")
                    enqueue("""{"fresh":false}""")
                    api<MemoryApi>()
                } else {
                    fixtureClient(live)
                }
            val initial = client.chatDefault().fresh
            try {
                assertEquals(
                    !initial,
                    client
                        .setChatDefault(
                            com.gaiaframework.gaia.core.network.dto
                                .FreshChatDto(!initial),
                        ).fresh,
                )
                assertEquals(!initial, client.chatDefault().fresh)
            } finally {
                client.setChatDefault(
                    com.gaiaframework.gaia.core.network.dto
                        .FreshChatDto(initial),
                )
            }
            if (live == null) {
                assertEquals("/v1/memories/chat-default", server.takeRequest().path)
                assertEquals("""{"fresh":true}""", server.takeRequest().body.readUtf8())
            }
        }

    @Test fun organizeScopes() =
        runBlocking {
            val live = System.getenv("GAIA_MEMORY_FIXTURE_API")
            val project = System.getenv("GAIA_MEMORY_FIXTURE_PROJECT") ?: "c8a84dd8-b00a-4888-9f0c-49a34abb6bf9"
            val client =
                if (live == null) {
                    repeat(2) { enqueue("""{"queued":2}""") }
                    api<MemoryApi>()
                } else {
                    fixtureClient(live)
                }
            for (scope in listOf(null, project)) {
                val body =
                    kotlinx.serialization.json.buildJsonObject {
                        put("projectId", scope?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
                    }
                assertTrue(client.organize(body).queued >= 0)
                if (live == null) {
                    val request = server.takeRequest()
                    assertEquals("/v1/memories/organize", request.path)
                    assertEquals("POST", request.method)
                    assertEquals(body, json.parseToJsonElement(request.body.readUtf8()))
                }
            }
        }

    @Test fun memoryLearningContract() =
        runBlocking {
            val live = System.getenv("GAIA_MEMORY_FIXTURE_API")
            val client =
                if (live == null) {
                    enqueue("""{"enabled":true,"available":true}""")
                    enqueue(
                        """
                        {"memories":[{"id":"procedure","kind":"procedural","state":"verified",
                        "quote":"Fixed staging.","verification":"TLS passed.","conversationId":"c","messageId":"m",
                        "projectId":null,"observedAt":1,"pinned":false,"basis":"owner_statement","actions":[]}]}
                        """.trimIndent(),
                    )
                    enqueue("""{"id":"procedure"}""")
                    api<MemoryApi>()
                } else {
                    fixtureClient(live)
                }
            assertTrue(client.learningPreference().enabled)
            val item = client.learnedMemories().memories.first { it.kind == "procedural" && it.supersededAt == null }
            assertTrue(item.verification.isNotBlank())
            val result =
                client.changeLearned(
                    item.id,
                    com.gaiaframework.gaia.core.network.dto
                        .LearnedChangeDto(pinned = false),
                )
            assertEquals(item.id, result.id)
            if (live == null) {
                assertEquals("/v1/memories/learning", server.takeRequest().path)
                assertEquals("/v1/memories/learned", server.takeRequest().path)
                val edit = server.takeRequest()
                assertEquals("PATCH", edit.method)
                assertEquals("""{"pinned":false}""", edit.body.readUtf8())
            } else {
                assertFalse(
                    client
                        .learnedMemories()
                        .memories
                        .first { it.id == item.id }
                        .pinned,
                )
            }
        }
}
