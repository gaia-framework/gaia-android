package com.gaiaframework.gaia.core.model

data class EnvironmentConfiguration(
    val name: String,
    val apiBaseUrl: String,
    val webBaseUrl: String,
    val oauthClientId: String,
    val oauthCallbackUrl: String,
    val accountAccessCallbackUrl: String,
    val integrationCallbackUrl: String,
    val confirmedIssuer: String? = null,
    val serverGeneration: String? = null,
)
