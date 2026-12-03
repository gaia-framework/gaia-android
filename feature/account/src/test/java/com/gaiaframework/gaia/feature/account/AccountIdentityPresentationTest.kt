package com.gaiaframework.gaia.feature.account

import com.gaiaframework.gaia.core.model.AccountAccessCapabilities
import com.gaiaframework.gaia.core.model.AccountIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountIdentityPresentationTest {
    @Test
    fun `first-party and external identities are never mixed`() {
        assertEquals(AccountIdentityCategory.SIGN_IN, "email".identityCategory())
        assertEquals(AccountIdentityCategory.SIGN_IN, "msentra".identityCategory())
        assertEquals(AccountIdentityCategory.SIGN_IN, "apple".identityCategory())
        assertEquals(AccountIdentityCategory.SIGN_IN, "google".identityCategory())
        assertEquals(AccountIdentityCategory.EXTERNAL, "discord".identityCategory())
        assertEquals(AccountIdentityCategory.EXTERNAL, "slack".identityCategory())
        assertEquals(AccountIdentityCategory.EXTERNAL, "telegram".identityCategory())
        assertEquals(AccountIdentityCategory.AUDIT, "legacy-provider".identityCategory())
    }

    @Test
    fun `audit identities exclude sign-in and linked external accounts`() {
        val identities =
            listOf(
                identity("google"),
                identity("discord"),
                identity("legacy-provider"),
            )

        assertEquals(listOf("legacy-provider"), identities.auditOnly().map(AccountIdentity::provider))
    }

    @Test
    fun `server capabilities disable only affected sign-in providers`() {
        val capabilities =
            AccountAccessCapabilities(
                emailEnabled = true,
                passkeyEnabled = true,
                microsoftEnabled = false,
                appleEnabled = true,
                googleEnabled = false,
                accountEmailChangeEnabled = true,
            )

        assertTrue(SIGN_IN_IDENTITY_PROVIDERS.first { it.id == "email" }.isEnabled(capabilities))
        assertFalse(SIGN_IN_IDENTITY_PROVIDERS.first { it.id == "msentra" }.isEnabled(capabilities))
        assertTrue(SIGN_IN_IDENTITY_PROVIDERS.first { it.id == "apple" }.isEnabled(capabilities))
        assertFalse(SIGN_IN_IDENTITY_PROVIDERS.first { it.id == "google" }.isEnabled(capabilities))
        assertTrue(EXTERNAL_ACCOUNT_PROVIDERS.first().isEnabled(capabilities))
    }

    private fun identity(provider: String) =
        AccountIdentity(
            id = provider,
            provider = provider,
            email = null,
            displayName = null,
            unlinkable = true,
        )
}
