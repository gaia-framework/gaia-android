package com.gaiaframework.gaia

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.auth.HostedAccountReturn
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.data.features.HostedAccountLinks
import com.gaiaframework.gaia.core.data.features.NetworkAccountRepository
import com.gaiaframework.gaia.core.data.security.AndroidKeystoreCipher
import com.gaiaframework.gaia.core.data.store.ProtoSecureSessionStore
import com.gaiaframework.gaia.core.model.IdentityLinkResult
import com.gaiaframework.gaia.core.model.NativeExternalStatus
import com.gaiaframework.gaia.core.model.StoredRefreshCredential
import com.gaiaframework.gaia.core.network.AccountAccessApi
import com.gaiaframework.gaia.core.network.AccountApi
import com.gaiaframework.gaia.core.network.GoogleIdentityApi
import com.gaiaframework.gaia.core.network.auth.NetworkOAuthGateway
import com.gaiaframework.gaia.core.network.auth.OAuthApi
import java.net.InetAddress
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@RunWith(AndroidJUnit4::class)
class HostedMicrosoftLinkTest {
    @Test
    fun newlyLinkedMicrosoftAccountReturnsToAndroidOnce() = verifyReturn("linked")

    @Test
    fun alreadyLinkedMicrosoftAccountReturnsToAndroidOnce() = verifyReturn("already_linked")

    private fun verifyReturn(outcome: String) = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("account.example.test").build()
        val tls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
            val origin = server.url("/").newBuilder().host("account.example.test").build().toString()
            val config = AppConfigurationModule.environmentConfiguration(app).copy(
                webBaseUrl = origin,
                confirmedIssuer = origin,
                apiBaseUrl = origin,
                serverGeneration = UUID.randomUUID().toString(),
            )
            val api = Retrofit.Builder().baseUrl(origin)
                .client(OkHttpClient.Builder().dns { listOf(InetAddress.getByName("127.0.0.1")) }
                    .sslSocketFactory(tls.sslSocketFactory(), tls.trustManager).build())
                .addConverterFactory(Json.asConverterFactory("application/json".toMediaType())).build()
            val store = ProtoSecureSessionStore(app, AndroidKeystoreCipher(), config)
            val sessions = SessionManager(config, NetworkOAuthGateway(api.create(OAuthApi::class.java)), store)
            val returns = HostedAccountReturn(config, sessions)
            val access = api.create(AccountAccessApi::class.java)
            val accounts = NetworkAccountRepository(
                api.create(AccountApi::class.java), access, api.create(GoogleIdentityApi::class.java),
                Json, HostedAccountLinks(config, returns, access),
            )
            val expiry = Instant.now().plusSeconds(3600)
            store.writeRefreshCredential(StoredRefreshCredential("fixture-refresh", expiry.epochSecond))
            server.enqueue(MockResponse().setBody(
                """{"access_token":"fixture","refresh_token":"fixture-refresh","token_type":"Bearer","expires_in":3600,"session":{"id":"fixture","expiresAt":"$expiry"}}""",
            ))
            sessions.restore()
            assertEquals("/oauth/token", requireNotNull(server.takeRequest(5, TimeUnit.SECONDS)).path)
            val page = origin + "account-access/link"
            server.enqueue(MockResponse().setBody(
                """{"provider":"msentra","flow":"hosted_provider","authorizationUrl":"$page","expiresAt":"$expiry"}""",
            ))
            val link = accounts.beginIdentityLink("msentra", config.accountAccessCallbackUrl, null) as IdentityLinkResult.HostedProvider
            assertEquals("$page?link_result=v1", link.authorizationUrl)
            val request = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals("/auth/link-tokens", request.path)
            val body = JSONObject(request.body.readUtf8())
            assertEquals("msentra", body.getString("provider"))
            val redirect = Uri.parse(body.getString("redirectUri"))
            val callback = redirect.buildUpon().appendQueryParameter("linkProvider", "msentra")
                .appendQueryParameter("linkStatus", "success").appendQueryParameter("linkOutcome", outcome).build()
            val intent = Intent(Intent.ACTION_VIEW, callback).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(app.packageName)
            assertEquals(MainActivity::class.java.name, intent.resolveActivity(app.packageManager)?.className)
            val parser = NativeCallbackParser(config, returns::consume)
            assertNull(parser.parse(callback.toString().replace("msentra", "google"), 1))
            val result = requireNotNull(parser.parse(callback.toString(), 2))
            assertEquals(NativeExternalStatus.SUCCESS, result.status)
            assertEquals(outcome == "already_linked", result.alreadyLinked)
            assertNull(parser.parse(callback.toString(), 3))
        }
    }
}
