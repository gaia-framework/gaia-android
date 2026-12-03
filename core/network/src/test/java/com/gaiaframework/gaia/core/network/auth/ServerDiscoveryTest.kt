package com.gaiaframework.gaia.core.network.auth

import com.gaiaframework.gaia.core.network.di.NetworkProviders
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerDiscoveryTest {
    private val issuer = "https://accounts.example.test:8443"
    private val api = "$issuer/custom/v1"
    private val web = "https://web.example.test"
    private val callback = "https://connect.example.test/oauth/native/android/callback"
    private val metadata = """
        {
          "issuer":"$issuer",
          "authorization_endpoint":"$api/oauth/authorize",
          "token_endpoint":"$api/oauth/token",
          "revocation_endpoint":"$api/oauth/revoke",
          "code_challenge_methods_supported":["S256"],
          "gaia_mobile":{"version":1,"frontend_url":"$web","api_base_url":"$api","android_login":"verified_app_link_v1","android_redirect_uris":["$callback"]}
        }
    """.trimIndent()

    @Test
    fun limitsAuthenticatedRequestsToTheConfirmedApiAndSocketRoutes() {
        fun allowed(url: String, upgrade: Boolean = false): Boolean {
            val request = Request.Builder().url(url).apply { if (upgrade) header("Upgrade", "websocket") }.build()
            return NetworkProviders.allowsSelfHostedRequest(api.toHttpUrl(), request)
        }
        val health = Request.Builder().url("$issuer/health").build()
        assertEquals(true, NetworkProviders.allowsSelfHostedRequest(api.toHttpUrl(), health, allowHealth = true))
        assertEquals(false, allowed("$issuer/health"))
        for (invalid in listOf("$web/health", "$issuer/health/other", "$issuer/health?extra=1")) {
            val request = health.newBuilder().url(invalid).build()
            assertEquals(false, NetworkProviders.allowsSelfHostedRequest(api.toHttpUrl(), request, allowHealth = true))
        }
        assertEquals(true, allowed("$api/users/me"))
        for (path in listOf("/session", "/realtime", "/realtime/translations")) {
            assertEquals(true, allowed(issuer + path, true))
            assertEquals(false, allowed(issuer + path))
            assertEquals(false, allowed(web + path, true))
        }
        assertEquals(false, allowed("$issuer/session/other", true))
        assertEquals(false, allowed("https://accounts.example.test/session", true))
    }

    @Test
    fun rootMountStillProtectsOriginAndSpecialRoutes() {
        val base = issuer.toHttpUrl()
        fun allowed(url: String) = NetworkProviders.allowsSelfHostedRequest(base, Request.Builder().url(url).build())

        assertEquals(true, allowed("$issuer/users/me"))
        assertEquals(false, allowed("$web/users/me"))
        assertEquals(false, allowed("$issuer/health"))
        assertEquals(false, allowed("$issuer/realtime"))
    }

    @Test
    fun preservesSplitOriginsPortAndApiPrefix() {
        for (base in listOf(issuer, "$issuer/api/v1", api)) {
            assertEquals(DiscoveredServer(web, issuer, base), ServerDiscovery.parse(metadata.replace(api, base), callback))
        }
    }

    @Test
    fun requiresThisBuildsCallbackDuringDiscovery() {
        val placeholder = "https://app.example.test/oauth/native/android/callback"
        val unsupported = listOf(
            metadata.replace(callback, placeholder),
            metadata.replace(callback, "$callback/"),
            metadata.replace(",\"android_redirect_uris\":[\"$callback\"]", ""),
        )
        for (document in unsupported) {
            assertThrows(UnsupportedAndroidCallback::class.java) { ServerDiscovery.parse(document, callback) }
        }
        assertThrows(UnsupportedAndroidCallback::class.java) {
            ServerDiscovery.parse(metadata.replace(callback, placeholder), placeholder)
        }
    }

    @Test
    fun requiresConsistentEndpointsAndPlatformSupport() {
        listOf(
            metadata.replace("$api/oauth/token", "$web/oauth/token"),
            metadata.replace("verified_app_link_v1", "app_scheme_v1"),
            metadata.replace("S256", "plain"),
            metadata.replace("\"issuer\":\"$issuer\"", "\"issuer\":\"$issuer/\""),
        ).forEach {
            assertThrows(IllegalArgumentException::class.java) { ServerDiscovery.parse(it, callback) }
        }
    }
}
