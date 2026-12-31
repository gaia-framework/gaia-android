package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.NativeExternalFlow
import com.gaiaframework.gaia.core.model.NativeExternalStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NativeCallbackParserTest {
    private val parser = NativeCallbackParser(configuration())

    @Test
    fun `only a successful Microsoft link accepts a known outcome before consuming state`() {
        val config = configuration().copy(confirmedIssuer = "https://issuer.example.test")
        var consumed = 0
        val hosted = NativeCallbackParser(config) { _, _ -> (++consumed).toLong() }
        val base = "${config.accountAccessCallbackUrl}?native_mode=self_hosted&client_state=test"
        val success = "$base&linkProvider=msentra&linkStatus=success"
        assertNull(hosted.parse("$success&linkOutcome=unknown", 1))
        assertNull(hosted.parse("$success&linkOutcome=linked&linkOutcome=already_linked", 2))
        assertNull(hosted.parse("$base&linkProvider=google&linkStatus=success&linkOutcome=already_linked", 3))
        assertNull(hosted.parse("$base&linkProvider=msentra&linkStatus=error&linkOutcome=linked", 4))
        assertEquals(0, consumed)
        assertEquals(false, hosted.parse(success, 5)?.alreadyLinked)
    }

    @Test
    fun `invalid hosted result leaves its state available for one valid return`() {
        val config = configuration().copy(confirmedIssuer = "https://issuer.example.test")
        var consumed = false
        val hosted =
            NativeCallbackParser(config) { provider, state ->
                if (provider == "google" && state == "expected" && !consumed) 7L.also { consumed = true } else null
            }
        val base = "${config.accountAccessCallbackUrl}?native_mode=self_hosted&client_state=expected&linkProvider=google"
        assertNull(hosted.parse(base, 1))
        assertNull(hosted.parse("$base&linkStatus=", 1))
        assertNull(hosted.parse("$base&linkStatus=unexpected", 1))
        assertNull(hosted.parse("$base&linkStatus=error&error=${"x".repeat(181)}", 2))
        val result = hosted.parse("$base&linkStatus=success", 3)
        assertEquals(NativeExternalStatus.SUCCESS, result?.status)
        assertEquals(7L, result?.hostedAttemptId)
        assertNull(hosted.parse("$base&linkStatus=success", 4))
    }

    @Test
    fun `google integration accepts canonical status hints without changing other provider callbacks`() {
        val base = "https://chat.example.test/integrations/native/android/callback?integrationProvider="
        assertEquals(
            NativeExternalStatus.SUCCESS,
            parser.parse("${base}google&integrationStatus=connected&integrationTxnId=txn", 1)?.status,
        )
        assertEquals(
            NativeExternalStatus.ERROR,
            parser.parse("${base}google&integrationStatus=failed&integrationTxnId=txn", 2)?.status,
        )
        assertNull(parser.parse("${base}github&integrationStatus=connected", 3))
    }

    @Test
    fun `google callback retains bounded correlation and rejects duplicate or unsafe transaction ids`() {
        val base =
            "https://chat.example.test/integrations/native/android/callback" +
                "?integrationProvider=google&integrationStatus=success"
        assertEquals("txn-123", parser.parse("$base&integrationTxnId=txn-123", 10)?.integrationTxnId)
        assertNull(parser.parse("$base&integrationTxnId=one&integrationTxnId=two", 11))
        assertNull(parser.parse("$base&integrationTxnId=..%2Fevil", 12))
        assertNull(parser.parse("$base&integrationTxnId=${"x".repeat(129)}", 13))
    }

    @Test
    fun `parses the exact account access completion`() {
        val result =
            parser.parse(
                "https://chat.example.test/account-access/native/android/callback" +
                    "?linkProvider=msentra&linkStatus=success",
                generation = 7,
            )

        assertEquals(7L, result?.generation)
        assertEquals(NativeExternalFlow.ACCOUNT_ACCESS, result?.flow)
        assertEquals(NativeExternalStatus.SUCCESS, result?.status)
        assertEquals("msentra", result?.provider)
    }

    @Test
    fun `parses a bounded account access error`() {
        val result =
            parser.parse(
                "https://chat.example.test/account-access/native/android/callback" +
                    "?linkProvider=google&linkStatus=error&error=Linking+was+cancelled.&errorCode=identity_link_cancelled",
                generation = 8,
            )

        assertEquals(NativeExternalStatus.ERROR, result?.status)
        assertEquals("Linking was cancelled.", result?.errorMessage)
        assertEquals("identity_link_cancelled", result?.errorCode)
    }

    @Test
    fun `parses the exact integration completion`() {
        val result =
            parser.parse(
                "https://chat.example.test/integrations/native/android/callback" +
                    "?integrationProvider=github&integrationStatus=success",
                generation = 9,
            )

        assertEquals(NativeExternalFlow.INTEGRATION, result?.flow)
        assertEquals("github", result?.provider)
    }

    @Test
    fun `rejects substituted origins paths duplicate fields and unknown fields`() {
        assertNull(
            parser.parse(
                "https://evil.example/account-access/native/android/callback?linkProvider=google&linkStatus=success",
                1,
            ),
        )
        assertNull(
            parser.parse(
                "https://chat.example.test/account-access/native/android/other?linkProvider=google&linkStatus=success",
                2,
            ),
        )
        assertNull(
            parser.parse(
                "https://chat.example.test/account-access/native/android/callback" +
                    "?linkProvider=google&linkProvider=msentra&linkStatus=success",
                3,
            ),
        )
        assertNull(
            parser.parse(
                "https://chat.example.test/integrations/native/android/callback" +
                    "?integrationProvider=github&integrationStatus=success&next=evil",
                4,
            ),
        )
    }

    @Test
    fun `rejects missing malformed and fragment-bearing results`() {
        assertNull(
            parser.parse(
                "https://chat.example.test/account-access/native/android/callback?linkProvider=google",
                1,
            ),
        )
        assertNull(
            parser.parse(
                "https://chat.example.test/integrations/native/android/callback" +
                    "?integrationProvider=github&integrationStatus=complete",
                2,
            ),
        )
        assertNull(
            parser.parse(
                "https://chat.example.test/account-access/native/android/callback" +
                    "?linkProvider=google&linkStatus=success#fragment",
                3,
            ),
        )
    }

    private fun configuration() =
        EnvironmentConfiguration(
            name = "test",
            apiBaseUrl = "https://api.example.test/v1/",
            webBaseUrl = "https://chat.example.test/",
            oauthClientId = "gaia-android",
            oauthCallbackUrl = "https://chat.example.test/oauth/native/android/callback",
            accountAccessCallbackUrl = "https://chat.example.test/account-access/native/android/callback",
            integrationCallbackUrl = "https://chat.example.test/integrations/native/android/callback",
        )
}
