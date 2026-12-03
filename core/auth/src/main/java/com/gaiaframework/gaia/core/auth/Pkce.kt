package com.gaiaframework.gaia.core.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

data class PkceMaterial(
    val verifier: String,
    val challenge: String,
    val state: String,
)

object Pkce {
    private val random = SecureRandom()

    fun generate(): PkceMaterial {
        val verifier = randomBytes(64).base64Url()
        return PkceMaterial(verifier = verifier, challenge = challenge(verifier), state = randomBytes(32).base64Url())
    }

    fun restore(
        verifier: String,
        state: String,
    ): PkceMaterial {
        require(verifier.length in 43..128 && URL_SAFE.matches(verifier)) { "The stored PKCE verifier is invalid." }
        require(state.length in 32..256 && URL_SAFE.matches(state)) { "The stored OAuth state is invalid." }
        return PkceMaterial(verifier = verifier, challenge = challenge(verifier), state = state)
    }

    private fun challenge(verifier: String): String =
        MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)).base64Url()

    private fun randomBytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)

    private fun ByteArray.base64Url(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(this)

    private val URL_SAFE = Regex("^[A-Za-z0-9_-]+$")
}
