package com.gaiaframework.gaia.core.ui

import java.net.URI

/** Markdown links may open web pages, never intents, local files or executable schemes. */
object MarkdownLinkPolicy {
    fun allows(value: String): Boolean =
        runCatching {
            val uri = URI(value)
            uri.scheme?.lowercase() in setOf("https", "http") && !uri.host.isNullOrBlank() && uri.rawUserInfo == null
        }.getOrDefault(false)
}
