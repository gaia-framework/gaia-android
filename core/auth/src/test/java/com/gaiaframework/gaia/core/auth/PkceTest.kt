package com.gaiaframework.gaia.core.auth

import com.gaiaframework.gaia.core.domain.auth.OAuthFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class PkceTest {
    @Test
    fun `generates high entropy url safe material with a matching S256 challenge`() {
        val first = Pkce.generate()
        val second = Pkce.generate()

        assertTrue(first.verifier.length >= 43)
        assertTrue(first.state.length >= 43)
        assertTrue(URL_SAFE.matches(first.verifier))
        assertTrue(URL_SAFE.matches(first.challenge))
        assertTrue(URL_SAFE.matches(first.state))
        assertEquals(s256(first.verifier), first.challenge)
        assertNotEquals(first.verifier, second.verifier)
        assertNotEquals(first.state, second.state)
    }

    @Test
    fun `restores the same challenge only from valid persisted material`() {
        val generated = Pkce.generate()

        assertEquals(generated, Pkce.restore(generated.verifier, generated.state))
        assertThrows(IllegalArgumentException::class.java) { Pkce.restore("short", generated.state) }
        assertThrows(IllegalArgumentException::class.java) { Pkce.restore(generated.verifier, "state.with.dot") }
    }

    @Test
    fun `accepts only the exact secure native callback shape`() {
        val valid = OAuthCallbackValidator.requireValidRedirect("https://chat.gaiaframework.com/oauth/native/android/callback")

        assertEquals("chat.gaiaframework.com", valid.host)
        assertThrows(OAuthFailure.Protocol::class.java) {
            OAuthCallbackValidator.requireValidRedirect("http://chat.gaiaframework.com/oauth/native/android/callback")
        }
        assertThrows(OAuthFailure.Protocol::class.java) {
            OAuthCallbackValidator.requireValidRedirect("https://chat.gaiaframework.com/oauth/native/android/callback?next=bad")
        }
    }

    @Test
    fun `callback accepts one exact state and rejects duplicate or substituted parameters`() {
        val redirect = OAuthCallbackValidator.requireValidRedirect(CALLBACK)

        assertEquals(
            "code-value",
            OAuthCallbackValidator.authorizationCode("$CALLBACK?code=code-value&state=expected-state", redirect, "expected-state"),
        )
        listOf(
            "$CALLBACK?code=code-value&state=expected-state&state=attacker",
            "$CALLBACK?code=code-value&state=wrong-state",
            "$CALLBACK?code=code-value&state=expected-state&next=bad",
            "$CALLBACK?code=code-value&error=denied&state=expected-state",
            "https://evil.example/oauth/native/android/callback?code=code-value&state=expected-state",
        ).forEach { callback ->
            assertThrows(OAuthFailure.Protocol::class.java) {
                OAuthCallbackValidator.authorizationCode(callback, redirect, "expected-state")
            }
        }
    }

    private fun s256(verifier: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
        )

    private companion object {
        val URL_SAFE = Regex("^[A-Za-z0-9_-]+$")
        const val CALLBACK = "https://chat.gaiaframework.com/oauth/native/android/callback"
    }
}
