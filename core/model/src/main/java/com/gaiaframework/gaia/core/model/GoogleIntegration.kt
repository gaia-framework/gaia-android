package com.gaiaframework.gaia.core.model

data class IntegrationCapability(
    val id: String,
    val name: String,
    val description: String = "",
)

data class GoogleIntegrationAccount(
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
    val reportedMissing: List<String> = emptyList(),
) {
    val hasCalendarAccess: Boolean get() = enabledCapabilities.intersect(grantedCapabilities.toSet()).any { it.startsWith("calendar.") }
    val missingCapabilities: List<String> get() = (enabledCapabilities - grantedCapabilities.toSet()).union(reportedMissing).toList()
}

data class GoogleIntegrationAccounts(
    val accounts: List<GoogleIntegrationAccount> = emptyList(),
    val defaults: Map<String, String> = emptyMap(),
)

data class GoogleIntegrationStart(
    val txnId: String,
    val url: String,
)

object GoogleDownloadLink {
    const val MAX_BYTES = 10L * 1024 * 1024
    private val path = Regex("^/integrations/google/downloads/([A-Za-z0-9_-]{32})$")

    fun id(value: String): String? = path.matchEntire(value)?.groupValues?.get(1)

    fun safeFileName(value: String?): String = integrationDownloadFileName(value, "google-download.bin")
}

data class GoogleIntegrationTransaction(
    val txnId: String,
    val provider: String,
    val status: String,
    val providerAccountId: String? = null,
    val error: String? = null,
)
