package com.gaiaframework.code

import java.net.URI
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
        const val LINK_ACTIVITY = "$PACKAGE.SessionLinkActivity"
        const val ACTION = "$PACKAGE.OPEN_SESSION"
        const val SESSION = "$PACKAGE.SESSION"
        const val BINDING = "$PACKAGE.BINDING"

        private val opaque = Regex("[A-Za-z0-9_-]{1,128}")
        private val digest = Regex("[A-Za-z0-9_-]{43}")

        private const val SESSION_PREFIX = "gaia-code://session/"

        fun link(id: String): String? = id.takeIf(opaque::matches)?.let { SESSION_PREFIX + it }

        /** Compare the encoded form so percent escapes, authorities, extras and stray delimiters cannot change meaning. */
        fun linkedSession(raw: String?): String? =
            raw?.takeIf { it.startsWith(SESSION_PREFIX) }?.removePrefix(SESSION_PREFIX)?.takeIf(opaque::matches)

        fun webLink(
            id: String,
            origin: String?,
        ): String? {
            if (origin.isNullOrBlank() || !opaque.matches(id)) return null
            val url = runCatching { URI(origin) }.getOrNull() ?: return null
            if (url.scheme != "https" || url.host.isNullOrBlank() || url.rawUserInfo != null) return null
            if (url.rawPath !in setOf("", "/") || url.rawQuery != null || url.rawFragment != null) return null
            if (url.rawAuthority.endsWith(':') || url.port !in -1..65535 || url.port == 0) return null
            return "https://${url.rawAuthority}/?session=$id"
        }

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
