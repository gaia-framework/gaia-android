package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class MicrosoftIntegrationStartDto(
    val capabilities: List<String>,
    val redirectUri: String,
    val providerAccountId: String? = null,
)

@Serializable
data class MicrosoftIntegrationStartResponseDto(
    val txnId: String,
    val url: String,
)

@Serializable
data class MicrosoftIntegrationTransactionDto(
    val txnId: String,
    val provider: String,
    val status: String,
    val providerAccountId: String? = null,
    val error: String? = null,
)

@Serializable
data class MicrosoftIntegrationAccountDto(
    val provider: String = "microsoft",
    val providerAccountId: String,
    val providerAccountUsername: String,
    val email: String? = null,
    val displayName: String? = null,
    val grantedCapabilities: List<String> = emptyList(),
    val enabledCapabilities: List<String> = emptyList(),
    val reconnectRequired: Boolean = false,
    val isDefaultFor: List<String> = emptyList(),
    val revocationPending: Boolean = false,
    val preferredCalendarId: String? = null,
    val tenantId: String? = null,
    val accountKind: String? = null,
    val missingCapabilities: List<String> = emptyList(),
    val deskPermissions: DeskPermissionsDto? = null,
) {
    fun accountPermissions() = deskPermissions.mergeAccount(grantedCapabilities, enabledCapabilities, missingCapabilities, isDefaultFor)
}

@Serializable
data class MicrosoftIntegrationAccountsDto(
    val accounts: List<MicrosoftIntegrationAccountDto> = emptyList(),
    val defaults: Map<String, String> = emptyMap(),
)

@Serializable
data class MicrosoftIntegrationCapabilitiesDto(
    val enabledCapabilities: List<String>,
    val capabilityVersion: Int? = null,
)

@Serializable
data class MicrosoftIntegrationDefaultDto(
    val providerAccountId: String,
)
