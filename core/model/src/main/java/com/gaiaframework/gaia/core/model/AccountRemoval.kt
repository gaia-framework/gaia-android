package com.gaiaframework.gaia.core.model

enum class AccountRemovalMode(
    val confirmation: String,
    val action: String,
) {
    SCHEDULED("DELETE MY ACCOUNT", "account_deletion"),
    DUPLICATE("DELETE DUPLICATE ACCOUNT", "duplicate_resolution"),
}

data class DuplicateAccountSummary(
    val conversations: Int,
    val integrations: Int,
    val apiKeys: Int,
    val workspaces: Int,
)

// Deliberately not data classes: credentials must not appear in generated toString output.
class AccountRemovalProof(
    val password: String? = null,
    val passkey: String? = null,
    val totp: String? = null,
    val federated: String? = null,
)

class AccountVerification(
    val token: String,
    val expiresAt: String,
)

class FederatedAccountChallenge(
    val provider: String,
    val authorizationToken: String,
    val challengeToken: String,
    val expiresAt: String,
    val nonce: String? = null,
)

class NativeAccountVerification(
    val challenge: FederatedAccountChallenge,
    val serverClientId: String,
)
