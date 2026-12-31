package com.gaiaframework.gaia.core.domain.notifications

/** Only exact server notification actions can address a task. Never forward a free-form URL. */
object CodeAlert {
    private val route = Regex("code\\?session=([A-Za-z0-9_-]{1,128})")

    fun accepts(type: String?) = type == "code.review" || type == "code.attention"

    fun session(path: String?): String? = route.matchEntire(path.orEmpty())?.groupValues?.get(1)

    fun action(
        type: String?,
        href: String?,
    ): String? = href?.takeIf { type == "open_url" && it.startsWith('/') }?.drop(1)?.takeIf { session(it) != null }
}
