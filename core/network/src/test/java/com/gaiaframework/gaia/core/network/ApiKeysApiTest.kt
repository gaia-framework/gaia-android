package com.gaiaframework.gaia.core.network

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class ApiKeysApiTest {
    @Test fun `key management honors bare metadata array one-time secret and delete endpoint`() =
        runBlocking {
            MockWebServer().use { server ->
                val json = Json { ignoreUnknownKeys = true }
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(ApiKeysApi::class.java)
                server.enqueue(MockResponse().setBody("[{\"id\":\"owned\",\"name\":\"Fixture\",\"createdAt\":\"2026-10-17T12:00:00Z\"}]"))
                assertEquals("owned", api.keys().single().id)
                assertEquals("/api/v1/users/me/api-keys", server.takeRequest().path)
                server.enqueue(MockResponse().setBody("{\"apiKey\":\"fixture-secret\"}"))
                val created = api.create(CreateApiKeyDto("Fixture"))
                assertEquals("fixture-secret", created.apiKey)
                assertFalse(created.toString().contains("fixture-secret"))
                val request = server.takeRequest()
                assertEquals("POST", request.method)
                assertEquals(setOf("name"), json.parseToJsonElement(request.body.readUtf8()).jsonObject.keys)
                server.enqueue(MockResponse().setResponseCode(204))
                api.revoke("owned")
                assertEquals("DELETE", server.takeRequest().method)
            }
        }
}
