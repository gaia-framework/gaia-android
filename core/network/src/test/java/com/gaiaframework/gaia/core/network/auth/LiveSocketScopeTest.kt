package com.gaiaframework.gaia.core.network.auth

import com.gaiaframework.gaia.core.network.di.NetworkProviders
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSocketScopeTest {
    private val issuer = "https://accounts.example.test:8443"
    private val api = "$issuer/api/v1".toHttpUrl()

    private fun socket(url: String) =
        Request
            .Builder()
            .url(url)
            .header("Upgrade", "websocket")
            .build()

    @Test
    fun liveUpgradesUseTheConfirmedOriginWithEitherApiMount() {
        val request = socket("$issuer/live?authRenewal=1")
        for (base in listOf(api, issuer.toHttpUrl())) {
            assertTrue(NetworkProviders.allowsSelfHostedRequest(base, request))
            assertFalse(NetworkProviders.allowsSelfHostedRequest(base, request, allowHealth = true))
            val ordinaryRequest =
                request
                    .newBuilder()
                    .removeHeader("Upgrade")
                    .build()
            assertFalse(NetworkProviders.allowsSelfHostedRequest(base, ordinaryRequest))
        }
    }

    @Test
    fun liveUpgradesCannotLeaveTheConfirmedOriginOrUseOtherPaths() {
        for (url in listOf("$issuer/live/other", "https://accounts.example.test/live", "https://other.example.test:8443/live")) {
            assertFalse(NetworkProviders.allowsSelfHostedRequest(api, socket(url)))
        }
    }
}
