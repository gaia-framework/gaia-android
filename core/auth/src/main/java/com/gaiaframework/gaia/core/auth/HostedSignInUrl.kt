package com.gaiaframework.gaia.core.auth

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

internal object HostedSignInUrl {
    fun build(
        configuration: EnvironmentConfiguration,
        pkce: PkceMaterial,
        redirectUri: String,
    ): String {
        val authorizationUrl =
            endpoint(configuration.apiBaseUrl, "oauth/authorize").withQuery(
                "client_id" to configuration.oauthClientId,
                "response_type" to "code",
                "redirect_uri" to redirectUri,
                "code_challenge" to pkce.challenge,
                "code_challenge_method" to "S256",
                "scope" to "openid profile offline_access",
                "state" to pkce.state,
            )
        val loginTarget = if (configuration.confirmedIssuer == null) authorizationUrl else "$authorizationUrl&native_mode=self_hosted"
        return endpoint(configuration.webBaseUrl, "login").withQuery(
            "redirect" to loginTarget,
            "prompt" to "login",
            "native_oauth" to "1",
        )
    }

    private fun endpoint(baseUrl: String, pathSuffix: String): String {
        val base = URI(baseUrl)
        val isCleanHttps =
            base.scheme == "https" &&
                !base.host.isNullOrBlank() &&
                base.userInfo == null &&
                base.query == null &&
                base.fragment == null
        require(isCleanHttps) {
            "GAIA hosted sign-in requires a clean HTTPS base URL."
        }
        require(base.host != DEVELOPMENT_PLACEHOLDER_HOST) {
            "GAIA development sign-in is not configured."
        }
        val path = "${base.path.orEmpty().trimEnd('/')}/$pathSuffix"
        return URI(base.scheme, null, base.host, base.port, path, null, null).toASCIIString()
    }

    private fun String.withQuery(vararg parameters: Pair<String, String>): String =
        "$this?${parameters.joinToString("&") { (name, value) -> "${name.urlEncoded()}=${value.urlEncoded()}" }}"

    private fun String.urlEncoded(): String =
        URLEncoder.encode(this, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private const val DEVELOPMENT_PLACEHOLDER_HOST = "example.ngrok.app"
}
