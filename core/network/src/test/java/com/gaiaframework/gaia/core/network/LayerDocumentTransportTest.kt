package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.LayerDocumentRequest
import com.gaiaframework.gaia.core.network.auth.AccessTokenInterceptor
import com.gaiaframework.gaia.core.network.auth.SessionAuthenticator
import com.gaiaframework.gaia.core.network.di.MediaCreationApiProvider
import com.gaiaframework.gaia.core.network.di.NetworkProviders
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import java.io.IOException

class LayerDocumentTransportTest {
    @Test fun lostResponseAndImmediateServiceRetryNeverResubmitAPaidExtraction() =
        runBlocking {
            MockWebServer().use { server ->
                val api = mediaApi(server)
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
                server.enqueue(unavailable())
                server.enqueue(document())

                val lost = runCatching { api.layerDocument(LayerDocumentRequest("image")) }.exceptionOrNull()
                assertTrue(lost is IOException)
                assertEquals(1, server.requestCount)

                val design = LayerDocumentRequest("image", "fixture/design")
                val failure = runCatching { api.layerDocument(design) }.exceptionOrNull()
                assertEquals(503, (failure as? HttpException)?.code())
                assertEquals(2, server.requestCount)
            }
        }

    @Test fun savedReadRetriesAndAuthenticationRefreshRemainAvailable() =
        runBlocking {
            MockWebServer().use { server ->
                val api = mediaApi(server)
                server.enqueue(unavailable())
                server.enqueue(document())
                val saved = LayerDocumentRequest("image", layerDocumentId = "saved")
                assertEquals("<svg/>", api.layerDocument(saved).svg)
                assertEquals(2, server.requestCount)

                server.enqueue(MockResponse().setResponseCode(401))
                server.enqueue(document())
                assertEquals("<svg/>", api.layerDocument(LayerDocumentRequest("image", "fixture/text")).svg)
                assertEquals(4, server.requestCount)
            }
        }

    private fun unavailable() = MockResponse().setResponseCode(503).setHeader("Retry-After", "0")

    private fun document() = MockResponse().setBody("""{"svg":"<svg/>"}""")

    private fun mediaApi(server: MockWebServer): MediaCreationApi {
        val sessions = mockk<SessionManager>()
        every { sessions.state } returns MutableStateFlow<AuthSessionState>(AuthSessionState.SignedIn(100, 1))
        coEvery { sessions.accessToken() } returns "fixture"
        coEvery { sessions.refreshAfterUnauthorized(any()) } returns "renewed"
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor(AccessTokenInterceptor(sessions))
                .authenticator(SessionAuthenticator(sessions))
                .build()
        val config = EnvironmentConfiguration("fixture", server.url("/api/v1/").toString(), "", "", "", "", "")
        val retrofit = NetworkProviders.authenticatedRetrofit(config, NetworkProviders.json(), client)
        return MediaCreationApiProvider.mediaCreationApi(retrofit, client, sessions)
    }
}
