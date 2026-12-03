package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.model.MessageWebSource
import com.gaiaframework.gaia.core.model.MessageWebSources
import java.net.URI
import java.util.Locale

/** A presentation projection; canonical observations retain their identity and metadata. */
internal data class MessageSourcePage(
    val url: String,
    val domain: String,
    val title: String,
    val opened: Boolean,
    val citedInAnswer: Boolean,
    val observedAt: String,
    val faviconUrl: String?,
)

internal fun MessageWebSources?.displayPages(): List<MessageSourcePage> {
    if (this?.version != 1) return emptyList()

    return entries
        .mapNotNull(::viewableObservation)
        .groupBy { it.pageUrl }
        .values
        .map(::summarizePage)
        .sortedByDescending { it.citedInAnswer }
}

private data class ViewableObservation(
    val source: MessageWebSource,
    val url: String,
    val pageUrl: String,
    val domain: String,
    val title: String?,
)

private fun viewableObservation(source: MessageWebSource): ViewableObservation? {
    if (source.observedKind !in setOf("search_result", "extracted_page")) return null
    if (source.url.any { it.code <= 32 || it.code == 127 }) return null
    if (!WebSourceLinkPolicy.allows(source.url)) return null

    val uri = URI(source.url)
    val domain = uri.host.lowercase(Locale.ROOT)
    val pageUrl = uri.normalizedPageUrl()

    return ViewableObservation(
        source,
        pageUrl + uri.rawFragment?.let { "#$it" }.orEmpty(),
        pageUrl,
        domain,
        source.title.descriptiveTitle(domain),
    )
}

private fun URI.normalizedPageUrl(): String {
    val scheme = scheme.lowercase(Locale.ROOT)
    val domain = host.lowercase(Locale.ROOT)
    val defaultPort = if (scheme == "https") 443 else 80
    val normalizedPort = port.takeUnless { it == -1 || it == defaultPort }?.let { ":$it" }.orEmpty()
    val path = rawPath.ifEmpty { "/" }
    val query = rawQuery?.let { "?$it" }.orEmpty()
    return "$scheme://$domain$normalizedPort$path$query"
}

private fun String?.descriptiveTitle(domain: String): String? =
    this?.trim()?.takeIf { it.isNotEmpty() && !it.equals(domain, ignoreCase = true) && !it.isLiteralWebUrl() }

private fun String.isLiteralWebUrl(): Boolean =
    runCatching { URI(this).let { it.scheme?.lowercase(Locale.ROOT) in setOf("http", "https") && !it.host.isNullOrBlank() } }
        .getOrDefault(false)

private fun summarizePage(observations: List<ViewableObservation>): MessageSourcePage {
    val opened = observations.firstOrNull { it.source.observedKind == "extracted_page" }
    val representative = opened ?: observations.first()
    val title =
        observations.firstOrNull { it.source.observedKind == "extracted_page" && it.title != null }?.title
            ?: observations.firstOrNull { it.title != null }?.title
            ?: representative.domain

    val faviconUrl =
        (listOfNotNull(opened) + observations)
            .firstNotNullOfOrNull { it.source.faviconUrl?.let(SourceIconPolicy::url) }

    return MessageSourcePage(
        url = representative.url,
        domain = representative.domain,
        title = title,
        opened = opened != null,
        citedInAnswer = observations.any { it.source.citedInAnswer },
        observedAt = representative.source.observedAt,
        faviconUrl = faviconUrl,
    )
}
