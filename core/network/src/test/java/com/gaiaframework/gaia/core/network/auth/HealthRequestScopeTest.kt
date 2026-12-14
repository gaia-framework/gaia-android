package com.gaiaframework.gaia.core.network.auth

import com.gaiaframework.gaia.core.network.di.NetworkProviders
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthRequestScopeTest {
    @Test
    fun readinessOnlyUsesUnauthenticatedSameOriginGet() {
        val origin = "https://api.example.test:8443"
        val base = "$origin/api/v1".toHttpUrl()
        val health = request("$origin/health/ready")
        assertTrue(NetworkProviders.allowsSelfHostedRequest(base, health, allowHealth = true))
        assertFalse(NetworkProviders.allowsSelfHostedRequest(base, health))
        val head =
            health
                .newBuilder()
                .head()
                .build()
        assertFalse(NetworkProviders.allowsSelfHostedRequest(base, head, allowHealth = true))
        for (path in listOf("/health/ready?test=1", "/health/ready/other", "/health/live")) {
            assertFalse(NetworkProviders.allowsSelfHostedRequest(base, request(origin + path), allowHealth = true))
        }
        val otherHost = request("https://web.example.test:8443/health/ready")
        assertFalse(NetworkProviders.allowsSelfHostedRequest(base, otherHost, allowHealth = true))
    }

    private fun request(url: String) =
        Request
            .Builder()
            .url(url)
            .build()
}
