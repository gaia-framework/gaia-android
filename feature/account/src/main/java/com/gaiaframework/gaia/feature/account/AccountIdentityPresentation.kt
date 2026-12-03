package com.gaiaframework.gaia.feature.account

import com.gaiaframework.gaia.core.model.AccountAccessCapabilities
import com.gaiaframework.gaia.core.model.AccountIdentity

internal enum class AccountIdentityCategory {
    SIGN_IN,
    EXTERNAL,
    AUDIT,
}

internal data class AccountIdentityProvider(
    val id: String,
    val title: String,
    val description: String,
    val category: AccountIdentityCategory,
)

internal val SIGN_IN_IDENTITY_PROVIDERS =
    listOf(
        AccountIdentityProvider(
            id = "email",
            title = "Email",
            description = "Sign in and recover your account with email.",
            category = AccountIdentityCategory.SIGN_IN,
        ),
        AccountIdentityProvider(
            id = "msentra",
            title = "Microsoft",
            description = "Sign in with a work, school or personal Microsoft account.",
            category = AccountIdentityCategory.SIGN_IN,
        ),
        AccountIdentityProvider(
            id = "apple",
            title = "Apple",
            description = "Sign in with your Apple account.",
            category = AccountIdentityCategory.SIGN_IN,
        ),
        AccountIdentityProvider(
            id = "google",
            title = "Google",
            description = "Sign in with your Google account.",
            category = AccountIdentityCategory.SIGN_IN,
        ),
    )

internal val EXTERNAL_ACCOUNT_PROVIDERS =
    listOf(
        AccountIdentityProvider(
            id = "discord",
            title = "Discord",
            description = "Community identity for assistant access and bot-initiated claims.",
            category = AccountIdentityCategory.EXTERNAL,
        ),
        AccountIdentityProvider(
            id = "slack",
            title = "Slack",
            description = "Workspace identity for collaboration and Slack-native access.",
            category = AccountIdentityCategory.EXTERNAL,
        ),
        AccountIdentityProvider(
            id = "telegram",
            title = "Telegram",
            description = "Telegram identity for direct messaging and linked external access.",
            category = AccountIdentityCategory.EXTERNAL,
        ),
    )

internal fun String.identityCategory(): AccountIdentityCategory =
    when (this) {
        in SIGN_IN_IDENTITY_PROVIDERS.map(AccountIdentityProvider::id) -> AccountIdentityCategory.SIGN_IN
        in EXTERNAL_ACCOUNT_PROVIDERS.map(AccountIdentityProvider::id) -> AccountIdentityCategory.EXTERNAL
        else -> AccountIdentityCategory.AUDIT
    }

internal fun List<AccountIdentity>.forProvider(provider: String): List<AccountIdentity> =
    filter { identity -> identity.provider == provider }

internal fun List<AccountIdentity>.auditOnly(): List<AccountIdentity> =
    filter { identity -> identity.provider.identityCategory() == AccountIdentityCategory.AUDIT }

internal fun AccountIdentityProvider.isEnabled(capabilities: AccountAccessCapabilities?): Boolean =
    when (id) {
        "email" -> capabilities?.emailEnabled != false
        "msentra" -> capabilities?.microsoftEnabled != false
        "apple" -> capabilities?.appleEnabled != false
        "google" -> capabilities?.googleEnabled != false
        else -> true
    }

internal fun String.providerDisplayName(): String {
    val normalized = lowercase()
    return (SIGN_IN_IDENTITY_PROVIDERS + EXTERNAL_ACCOUNT_PROVIDERS)
        .firstOrNull { provider -> provider.id == normalized }
        ?.title
        ?: normalized.replaceFirstChar(Char::uppercase)
}
