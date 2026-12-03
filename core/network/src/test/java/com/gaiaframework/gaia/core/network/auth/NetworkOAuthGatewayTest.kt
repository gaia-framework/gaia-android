package com.gaiaframework.gaia.core.network.auth

import com.gaiaframework.gaia.core.domain.auth.OAuthFailure
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class NetworkOAuthGatewayTest {
    private lateinit var server: MockWebServer
    private lateinit var gateway: NetworkOAuthGateway

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val json = Json { ignoreUnknownKeys = true }
        val api =
            Retrofit.Builder()
                .baseUrl(server.url("/v1/"))
                .client(OkHttpClient())
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(OAuthApi::class.java)
        gateway = NetworkOAuthGateway(api)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `authorization exchange uses exact PKCE form and ignores forward fields`() =
        runBlocking {
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """{
                            "access_token":"access",
                            "refresh_token":"refresh",
                            "expires_in":3600,
                            "token_type":"Bearer",
                            "scope":"openid",
                            "session":{
                                "id":"session-1",
                                "expiresAt":"2999-01-01T00:00:00.000Z",
                                "authenticationProvider":"google"
                            },
                            "future_field":true
                        }""".trimIndent(),
                    ),
            )

            val result =
                gateway.exchangeAuthorizationCode(
                    code = "code-value",
                    redirectUri = "https://chat.gaiaframework.com/oauth/native/android/callback",
                    codeVerifier = "verifier-value",
                    clientId = "gaia-android",
                )

            val request = server.takeRequest()
            val body = request.body.readUtf8()
            assertEquals("/v1/oauth/token", request.path)
            assertEquals("POST", request.method)
            assertTrue(body.contains("grant_type=authorization_code"))
            assertTrue(body.contains("client_id=gaia-android"))
            assertTrue(body.contains("code_verifier=verifier-value"))
            assertEquals("access", result.accessToken)
            assertEquals("refresh", result.refreshToken)
            assertEquals("session-1", result.authorizationSessionId)
            assertEquals("google", result.authenticationProvider)
        }

    @Test
    fun `invalid grant is typed separately from temporary server failure`() {
        server.enqueue(MockResponse().setResponseCode(400).setBody("{\"error\":\"invalid_grant\"}"))
        val invalidGrant = runCatching { runBlocking { gateway.refresh("refresh", "gaia-android") } }.exceptionOrNull()

        server.enqueue(MockResponse().setResponseCode(503).setBody("{\"error\":\"unavailable\"}"))
        val temporary = runCatching { runBlocking { gateway.refresh("refresh", "gaia-android") } }.exceptionOrNull()

        assertTrue(invalidGrant is OAuthFailure.InvalidGrant)
        assertTrue(temporary is OAuthFailure.Temporary)
    }
}
