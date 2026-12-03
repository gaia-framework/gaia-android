package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.network.GaiaApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class ConversationDefaultsContractTest {
    @Test fun `creation sends supported generation settings and reopened metadata retains them`() =
        runBlocking {
            MockWebServer().use { server ->
                val json = Json { explicitNulls = false }
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(
                            server.url("/api/v1/"),
                        ).addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(GaiaApi::class.java)
                val repository = NetworkConversationRepository(api, io.mockk.mockk())
                val settings = JsonObject(mapOf("reasoningEffort" to JsonPrimitive("high")))
                val response = """{"id":"owned","title":"Fixture","model":"reasoner","settings":{"reasoningEffort":"high"}}"""
                server.enqueue(MockResponse().setBody(response))
                repository.create(NewConversation("Fixture", "reasoner", settings = settings))
                val creation = server.takeRequest()
                assertEquals("/api/v1/conversations", creation.path)
                assertEquals(settings, json.parseToJsonElement(creation.body.readUtf8()).jsonObject["settings"])
                server.enqueue(MockResponse().setBody(response))
                val reopened = repository.conversation("owned")
                assertEquals("high", reopened.reasoningEffort)
                assertEquals(settings, reopened.llmSettings)
                server.takeRequest()
                server.enqueue(MockResponse().setBody("""{"id":"plain","title":"Plain","model":"plain"}"""))
                repository.create(NewConversation("Plain", "plain"))
                assertFalse(json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject.containsKey("settings"))
            }
        }
}
