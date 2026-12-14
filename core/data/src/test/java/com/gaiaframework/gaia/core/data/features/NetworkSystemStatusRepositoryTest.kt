package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.SystemAvailability
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@Suppress("DEPRECATION")
class NetworkSystemStatusRepositoryTest {
    private val ready = """{"ready":true,"initialized":true,"draining":false,"dependencies":{"database":"ready"}}"""

    @Test
    fun readinessUsesApiOriginRootAndDoesNotExposeServerMessages() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(json(ready).setHeader("x-gaia-version", "2.0.1-beta.2"))
                val status = repository(server).check()
                assertEquals(SystemAvailability.READY, status.availability)
                assertEquals(200, status.httpStatus)
                assertEquals("2.0.1-beta.2", status.version)
                val request = server.takeRequest()
                assertEquals("/health/ready", request.path)
                assertEquals("application/json", request.getHeader("Accept"))
                assertNull(request.getHeader("Authorization"))
            }
        }

    @Test
    fun dependencyFailuresAndDrainingTakePrecedenceOverHttpSuccess() =
        runBlocking {
            MockWebServer().use { server ->
                val repository = repository(server)
                val unavailable = ready.replace(":\"ready\"", ":\"unavailable\"")
                for (body in listOf(ready.replace("true", "false"), ready.replace("false", "true"), unavailable)) {
                    server.enqueue(json(body))
                    assertEquals(SystemAvailability.NOT_READY, repository.check().availability)
                }
                server.enqueue(json(ready).setResponseCode(503))
                assertEquals(SystemAvailability.NOT_READY, repository.check().availability)
                assertEquals(4, server.requestCount)
            }
        }

    @Test
    fun webPagesNeverPassEvenWhenBothPathsServeTheApp() =
        runBlocking {
            MockWebServer().use { server ->
                repeat(2) {
                    server.enqueue(
                        MockResponse()
                            .setHeader("Content-Type", "text/html")
                            .setHeader("x-gaia-version", "<script>wrong</script>")
                            .setBody("<!doctype html><html><head>GAIA Framework</head></html>"),
                    )
                }
                val status = repository(server).check()
                assertEquals(SystemAvailability.UNVERIFIED, status.availability)
                assertNull(status.version)
                assertEquals("/health/ready", server.takeRequest().path)
                assertEquals("/health", server.takeRequest().path)
            }
        }

    @Test
    fun untrustedOrMalformedJsonDoesNotReportAvailability() =
        runBlocking {
            MockWebServer().use { server ->
                val repository = repository(server)
                for (payload in listOf("<html>", "{}", "[]", """{"ready":true}""", " ".repeat(20_000) + ready)) {
                    server.enqueue(json(payload))
                    val status = repository.check()
                    assertEquals(SystemAvailability.UNVERIFIED, status.availability)
                    assertNull(status.version)
                }
                server.enqueue(json(ready).setHeader("x-gaia-version", "<html>bad version</html>"))
                assertNull(repository.check().version)
            }
        }

    @Test
    fun legacyHealthOnlyProvesReachability() =
        runBlocking {
            MockWebServer().use { server ->
                val repository = repository(server)
                server.enqueue(MockResponse().setResponseCode(404))
                server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "text/html")
                        .setBody("OK"),
                )
                assertEquals(SystemAvailability.REACHABLE, repository.check().availability)
                server.enqueue(MockResponse().setResponseCode(405))
                server.enqueue(json("""{"status":"healthy","version":"2026.8.21"}"""))
                val result = repository.check()
                assertEquals("2026.8.21", result.version)
                assertEquals(SystemAvailability.REACHABLE, result.availability)
            }
        }

    @Test
    fun upstreamErrorsAreNotMaskedByLegacyProbes() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse()
                        .setResponseCode(502)
                        .setBody("<html>Bad gateway</html>"),
                )
                val result = repository(server).check()
                assertEquals(502, result.httpStatus)
                assertEquals(SystemAvailability.UNVERIFIED, result.availability)
                assertEquals(1, server.requestCount)
            }
        }

    private fun json(body: String) =
        MockResponse()
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    private fun repository(server: MockWebServer) =
        NetworkSystemStatusRepository(
            EnvironmentConfiguration(
                name = "test",
                apiBaseUrl = server.url("custom/api/v1/").toString(),
                webBaseUrl = server.url("/").toString(),
                oauthCallbackUrl = server.url("oauth/native/android/callback").toString(),
                oauthClientId = "gaia-android",
                accountAccessCallbackUrl = server.url("account-access/native/android/callback").toString(),
                integrationCallbackUrl = server.url("integrations/native/android/callback").toString(),
            ),
            OkHttpClient(),
            Json { ignoreUnknownKeys = true },
        )
}
