package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.network.GaiaApi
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

class ConversationRenameContractTest {
    @Test fun `rename sends only title preserving model instructions and reasoning settings`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setResponseCode(204))
                val json = Json { ignoreUnknownKeys = true }
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(GaiaApi::class.java)
                NetworkConversationRepository(api, io.mockk.mockk()).rename("owned", "Updated title")
                val request = server.takeRequest()
                assertEquals("PUT", request.method)
                assertEquals("/api/v1/conversations/owned", request.path)
                assertEquals(setOf("title"), json.parseToJsonElement(request.body.readUtf8()).jsonObject.keys)
            }
        }
}
