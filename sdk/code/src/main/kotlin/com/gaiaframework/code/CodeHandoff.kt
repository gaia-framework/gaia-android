package com.gaiaframework.code

import java.security.MessageDigest
import java.util.Base64

/** A navigation hint only. It never grants access to a session or chooses a server. */
class CodeHandoff private constructor(
    val sessionId: String,
    val serverBinding: String,
) {
    fun matches(server: String): Boolean = serverBinding == binding(server)

    companion object {
        const val PACKAGE = "com.gaiaframework.code.android"
        const val ACTIVITY = "$PACKAGE.HandoffActivity"
        const val ACTION = "$PACKAGE.OPEN_SESSION"
        const val SESSION = "$PACKAGE.SESSION"
        const val BINDING = "$PACKAGE.BINDING"

        private val opaque = Regex("[A-Za-z0-9_-]{1,128}")
        private val digest = Regex("[A-Za-z0-9_-]{43}")

        internal fun binding(apiBaseUrl: String): String {
            val endpoint = apiBaseUrl.trimEnd('/')
            require(endpoint.isNotBlank())
            val hash = MessageDigest.getInstance("SHA-256").digest(endpoint.encodeToByteArray())
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash)
        }

        fun parse(
            id: String?,
            serverBinding: String?,
        ): CodeHandoff? {
            if (id == null || !opaque.matches(id)) return null
            if (serverBinding == null || !digest.matches(serverBinding)) return null
            return CodeHandoff(id, serverBinding)
        }
    }
}
