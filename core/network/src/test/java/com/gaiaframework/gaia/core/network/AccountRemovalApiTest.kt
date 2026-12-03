package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.di.AccountRemovalApiModule
import com.gaiaframework.gaia.core.network.dto.AccountRemovalDto
import com.gaiaframework.gaia.core.network.dto.RemovalChallengeInputDto
import com.gaiaframework.gaia.core.network.dto.RemovalGoogleCompleteDto
import com.gaiaframework.gaia.core.network.dto.RemovalTotpDto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AccountRemovalApiTest {
    private val server = MockWebServer()
    private val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    private lateinit var api: AccountRemovalApi

    @Before fun setup() {
        server.start()
        api =
            AccountRemovalApiModule.accountRemovalApi(
                EnvironmentConfiguration("fixture", server.url("/api/v1/").toString(), "", "", "", "", ""),
                json,
            )
    }

    @After fun close() = server.shutdown()

    @Test fun `scheduled and duplicate deletion use distinct routes and proof fields`() =
        runBlocking {
            server.enqueue(MockResponse().setBody("""{"scheduledFor":"2099-01-01T00:00:00Z","message":"Scheduled"}"""))
            val scheduledResult = api.schedule("Bearer current", AccountRemovalDto("DELETE MY ACCOUNT", currentPassword = " secret "))
            assertEquals("2099-01-01T00:00:00Z", scheduledResult.scheduledFor)
            val scheduled = server.takeRequest()
            assertEquals("POST", scheduled.method)
            assertEquals("/api/v1/users/me/deletion/request", scheduled.path)
            assertEquals("Bearer current", scheduled.getHeader("Authorization"))
            val body = json.parseToJsonElement(scheduled.body.readUtf8()).jsonObject
            assertEquals(" secret ", body.getValue("currentPassword").jsonPrimitive.content)
            assertFalse(body.containsKey("verificationToken"))
            server.enqueue(MockResponse().setBody("""{"summary":{"conversations":2,"integrations":1,"apiKeys":3,"workspaces":4}}"""))
            val result = api.duplicate("Bearer current", AccountRemovalDto("DELETE DUPLICATE ACCOUNT", passkeyVerificationToken = "proof"))
            assertEquals(4, result.summary.workspaces)
            val duplicate = server.takeRequest()
            assertEquals("/api/v1/users/me/resolve-duplicate", duplicate.path)
            assertTrue(duplicate.body.readUtf8().contains("passkeyVerificationToken"))
        }

    @Test fun `Microsoft provider token is not replaced and Google nonce is forwarded`() =
        runBlocking {
            val verified = """{"verificationToken":"proof","expiresAt":"2099-01-01T00:00:00Z"}"""
            server.enqueue(MockResponse().setBody(verified))
            api.completeMicrosoft("Bearer microsoft", RemovalChallengeInputDto("challenge"))
            val microsoft = server.takeRequest()
            assertEquals("Bearer microsoft", microsoft.getHeader("Authorization"))
            assertEquals("/api/v1/auth/self-service-verification/msentra/complete", microsoft.path)
            server.enqueue(MockResponse().setBody(verified))
            api.completeGoogle(
                "Bearer gaia",
                RemovalGoogleCompleteDto("authorization", "challenge", "nonce", "credential", "self_service_verification"),
            )
            val google = server.takeRequest()
            val body = json.parseToJsonElement(google.body.readUtf8()).jsonObject
            assertEquals("self_service_verification", body.getValue("purpose").jsonPrimitive.content)
            assertEquals("nonce", body.getValue("nonce").jsonPrimitive.content)
            assertEquals("authorization", body.getValue("authorizationToken").jsonPrimitive.content)
            assertEquals("Bearer gaia", google.getHeader("Authorization"))
        }

    @Test fun `authenticator verification retains action binding`() =
        runBlocking {
            server.enqueue(MockResponse().setBody("""{"verificationToken":"proof","expiresAt":"2099-01-01T00:00:00Z"}"""))
            api.completeTotp("Bearer gaia", RemovalTotpDto("duplicate_resolution", "challenge", "123456"))
            val request = server.takeRequest()
            assertEquals("/api/v1/auth/totp/step-up/complete", request.path)
            val action =
                json
                    .parseToJsonElement(request.body.readUtf8())
                    .jsonObject
                    .getValue("action")
                    .jsonPrimitive.content
            assertEquals("duplicate_resolution", action)
        }

    @Test fun `lost response is not retried and redirects are not followed`() =
        runBlocking {
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            assertTrue(runCatching { api.schedule("Bearer gaia", AccountRemovalDto("DELETE MY ACCOUNT")) }.isFailure)
            assertEquals(1, server.requestCount)
            server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", server.url("/other")))
            assertTrue(runCatching { api.schedule("Bearer gaia", AccountRemovalDto("DELETE MY ACCOUNT")) }.isFailure)
            assertEquals(2, server.requestCount)
        }
}
