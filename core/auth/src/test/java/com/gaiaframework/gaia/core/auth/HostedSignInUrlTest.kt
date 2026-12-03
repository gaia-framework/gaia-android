package com.gaiaframework.gaia.core.auth

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class HostedSignInUrlTest {
    @Test
    fun `opens hosted login with a complete PKCE authorization redirect`() {
        val url = HostedSignInUrl.build(CONFIGURATION, PKCE, CONFIGURATION.oauthCallbackUrl)
        val login = URI(url)

        assertEquals("https", login.scheme)
        assertEquals("android-login.example.test", login.host)
        assertEquals("/login", login.path)
        assertEquals("login", login.queryParameters().getValue("prompt"))
        assertEquals("1", login.queryParameters().getValue("native_oauth"))

        val authorization = URI(login.queryParameters().getValue("redirect"))
        val parameters = authorization.queryParameters()
        assertEquals("/api/v1/oauth/authorize", authorization.path)
        assertEquals("gaia-android", parameters.getValue("client_id"))
        assertEquals("code", parameters.getValue("response_type"))
        assertEquals(CONFIGURATION.oauthCallbackUrl, parameters.getValue("redirect_uri"))
        assertEquals(PKCE.challenge, parameters.getValue("code_challenge"))
        assertEquals("S256", parameters.getValue("code_challenge_method"))
        assertEquals("openid profile offline_access", parameters.getValue("scope"))
        assertEquals(PKCE.state, parameters.getValue("state"))
    }

    @Test
    fun `refuses to launch the compile-only development placeholder`() {
        val placeholder =
            CONFIGURATION.copy(
                apiBaseUrl = "https://example.ngrok.app/api/v1/",
                webBaseUrl = "https://example.ngrok.app/",
                oauthCallbackUrl = "https://example.ngrok.app/oauth/native/android/callback",
            )

        val error =
            assertThrows(IllegalArgumentException::class.java) {
                HostedSignInUrl.build(placeholder, PKCE, placeholder.oauthCallbackUrl)
            }

        assertEquals("GAIA development sign-in is not configured.", error.message)
    }

    private fun URI.queryParameters(): Map<String, String> =
        rawQuery
            .orEmpty()
            .split('&')
            .filter(String::isNotBlank)
            .associate { parameter ->
                val parts = parameter.split('=', limit = 2)
                parts[0].decoded() to parts.getOrElse(1) { "" }.decoded()
            }

    private fun String.decoded(): String = URLDecoder.decode(this, StandardCharsets.UTF_8)

    private companion object {
        val CONFIGURATION =
            EnvironmentConfiguration(
                name = "development",
                apiBaseUrl = "https://android-login.example.test/api/v1/",
                webBaseUrl = "https://android-login.example.test/",
                oauthClientId = "gaia-android",
                oauthCallbackUrl =
                    "https://android-login.example.test/oauth/native/android/callback",
                accountAccessCallbackUrl =
                    "https://android-login.example.test/account-access/native/android/callback",
                integrationCallbackUrl =
                    "https://android-login.example.test/integrations/native/android/callback",
            )
        val PKCE = PkceMaterial(verifier = "verifier", challenge = "challenge", state = "state-value")
    }
}
