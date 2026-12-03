package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkSystemStatusRepositoryTest {
    @Test
    fun `health check uses origin root and maps version`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse()
                        .setHeader("content-type", "application/json")
                        .setBody("""{"status":"healthy","version":"2026.8.21"}"""),
                )
                val repository =
                    NetworkSystemStatusRepository(
                        configuration(server),
                        OkHttpClient(),
                        Json { ignoreUnknownKeys = true },
                    )

                val status = repository.check()

                assertTrue(status.reachable)
                assertEquals(200, status.httpStatus)
                assertEquals("2026.8.21", status.version)
                assertEquals("healthy", status.detail)
                assertEquals("/health", server.takeRequest().path)
            }
        }

    private fun configuration(server: MockWebServer) =
        EnvironmentConfiguration(
            name = "test",
            apiBaseUrl = server.url("api/v1/").toString(),
            webBaseUrl = server.url("/").toString(),
            oauthCallbackUrl = server.url("oauth/native/android/callback").toString(),
            oauthClientId = "gaia-android",
            accountAccessCallbackUrl = server.url("account-access/native/android/callback").toString(),
            integrationCallbackUrl = server.url("integrations/native/android/callback").toString(),
        )
}
