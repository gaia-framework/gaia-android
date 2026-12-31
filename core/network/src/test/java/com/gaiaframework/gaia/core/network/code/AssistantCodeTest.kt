package com.gaiaframework.gaia.core.network.code

import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeFailure
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit

class AssistantCodeTest {
    private fun clientBuilder() = OkHttpClient.Builder().retryOnConnectionFailure(false).addNetworkInterceptor(codeRetryPolicy)

    private fun MockWebServer.codeApi(client: OkHttpClient) =
        codeSessions(
            Retrofit
                .Builder()
                .client(client)
                .baseUrl(url("/"))
                .build(),
        )

    @Test
    fun immediateServiceRetryDoesNotIssueASecondPairingCode() =
        runBlocking {
            MockWebServer().use { server ->
                val api = server.codeApi(clientBuilder().build())
                server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
                server.enqueue(MockResponse().setResponseCode(409))
                val error = runCatching { api.pairing() }.exceptionOrNull() as CodeFailure
                assertEquals(503, error.status)
                assertEquals(1, server.requestCount)
                assertEquals("/code/pairings", server.takeRequest().path)
            }
        }

    @Test
    fun codeCommandsCanStillRenewAuthenticationAfterAnExplicitRejection() =
        runBlocking {
            MockWebServer().use { server ->
                val client =
                    clientBuilder()
                        .authenticator { _, response ->
                            response.request
                                .newBuilder()
                                .header("X-Renewed", "yes")
                                .build()
                        }.build()
                val api = server.codeApi(client)
                server.enqueue(MockResponse().setResponseCode(401))
                server.enqueue(MockResponse().setBody("""{"code":"demo","expiresAt":"soon"}"""))
                assertEquals("demo", api.pairing().code)
                assertEquals(2, server.requestCount)
                assertEquals(null, server.takeRequest().getHeader("X-Renewed"))
                assertEquals("yes", server.takeRequest().getHeader("X-Renewed"))
            }
        }

    @Test
    fun pathsAreRelativeToConfiguredApiAndVersionIsPreserved() =
        runBlocking {
            MockWebServer().use { server ->
                val api = codeSessions(Retrofit.Builder().baseUrl(server.url("/custom/api/v1/")).build())
                val snapshot =
                    """{"id":"demo","title":"Fix","repository":"Calendar","branch":"develop","host":"Runner",
                "model":"test","state":"running","version":9,"updatedAt":"today"}"""
                server.enqueue(MockResponse().setBody(snapshot))
                val session = api.detail("demo")
                assertEquals("/custom/api/v1/code/sessions/demo", server.takeRequest().path)
                server.enqueue(MockResponse().setResponseCode(409))
                val command = CodeCommand.Stop(session)
                val error = runCatching { api.submit(command) }.exceptionOrNull() as CodeFailure
                assertTrue(error.conflict)
                val stop = server.takeRequest()
                assertEquals("POST", stop.method)
                assertEquals("/custom/api/v1/code/sessions/demo/stop", stop.path)
                assertEquals("""{"requestId":"${command.requestId}","version":9}""", stop.body.readUtf8())
            }
        }
}
