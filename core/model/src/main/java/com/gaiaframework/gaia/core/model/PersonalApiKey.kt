package com.gaiaframework.gaia.core.model

data class PersonalApiKey(
    val id: String,
    val name: String,
    val createdAt: String?,
    val lastUsedAt: String? = null,
)

/** Memory-only secret. Diagnostic rendering must never expose its value. */
class ApiKeySecret(
    private val value: String,
) {
    fun reveal(): String = value

    override fun toString(): String = "ApiKeySecret(<redacted>)"
}
