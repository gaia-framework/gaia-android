package com.gaiaframework.gaia.core.network.code

import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeFailure
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit

class AssistantCodeTest {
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
