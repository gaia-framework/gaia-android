package com.gaiaframework.gaia.core.auth

import com.gaiaframework.gaia.core.domain.auth.OAuthFailure
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

object OAuthCallbackValidator {
    fun requireValidRedirect(value: String): URI {
        val uri = runCatching { URI(value) }.getOrElse { invalidRedirect() }
        if (!uri.isValidRedirect()) {
            invalidRedirect()
        }
        return uri
    }

    fun authorizationCode(callbackValue: String, redirect: URI, expectedState: String, expectedIssuer: String? = null): String {
        val callback = parseCallback(callbackValue)
        val parameters = callback.queryParameters()
        if (expectedIssuer != null && parameters.singleValue("iss") != expectedIssuer) invalidCallback()
        val permitted = if (expectedIssuer == null) parameters else parameters - "iss"
        validateCallback(callback, redirect, permitted, expectedState)
        val code = parameters.singleValue("code")?.takeIf(String::isNotBlank)
        val error = parameters.singleValue("error")
        return code ?: callbackFailure(error, parameters.singleValue("error_description"))
    }

    private fun parseCallback(value: String): URI =
        runCatching { URI(value) }.getOrElse { invalidCallback() }

    private fun validateCallback(
        callback: URI,
        redirect: URI,
        parameters: Map<String, List<String>>,
        expectedState: String,
    ) {
        if (!callback.matches(redirect)) invalidCallback()
        if (parameters.keys.any { it !in ALLOWED_PARAMETERS }) invalidCallback()
        val state = parameters.singleValue("state") ?: invalidCallback()
        if (!state.constantTimeEquals(expectedState)) invalidCallback()
        val hasCode = !parameters.singleValue("code").isNullOrBlank()
        val hasError = parameters.singleValue("error") != null
        if (hasCode == hasError) invalidCallback()
    }

    private fun URI.isValidRedirect(): Boolean =
        scheme == "https" &&
            !host.isNullOrBlank() &&
            port == -1 &&
            rawUserInfo == null &&
            rawPath == "/oauth/native/android/callback" &&
            rawQuery == null &&
            rawFragment == null

    private fun URI.matches(redirect: URI): Boolean =
        scheme == redirect.scheme &&
            host == redirect.host &&
            port == -1 &&
            rawUserInfo == null &&
            rawPath == redirect.rawPath &&
            rawFragment == null

    private fun URI.queryParameters(): Map<String, List<String>> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, MutableList<String>>()
        rawQuery.split('&').forEach { parameter ->
            val parts = parameter.split('=', limit = 2)
            val name = parts[0].decoded()
            val value = parts.getOrElse(1) { "" }.decoded()
            result.getOrPut(name) { mutableListOf() }.add(value)
        }
        return result
    }

    private fun Map<String, List<String>>.singleValue(name: String): String? =
        get(name)?.singleOrNull()?.takeIf { it.length <= MAX_CALLBACK_PARAMETER_LENGTH }

    private fun String.decoded(): String =
        runCatching { URLDecoder.decode(this, StandardCharsets.UTF_8.name()) }
            .getOrElse { invalidCallback() }

    private fun String.constantTimeEquals(expected: String): Boolean =
        MessageDigest.isEqual(toByteArray(Charsets.UTF_8), expected.toByteArray(Charsets.UTF_8))

    private fun invalidRedirect(): Nothing =
        throw OAuthFailure.Protocol("The OAuth callback does not match GAIA's Android callback contract.")

    private fun invalidCallback(): Nothing =
        throw OAuthFailure.Protocol("The sign-in callback could not be verified.")

    private fun callbackFailure(error: String?, description: String?): Nothing {
        val message = error?.let { description ?: it }
            ?: "The sign-in callback did not include an authorization code."
        throw OAuthFailure.Protocol(message)
    }

    private val ALLOWED_PARAMETERS = setOf("code", "state", "error", "error_description")
    private const val MAX_CALLBACK_PARAMETER_LENGTH = 2_048
}
