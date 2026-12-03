package com.gaiaframework.gaia.core.model

/** Extract only complete canonical relative routes, including inline code and structured receipts. */
object IntegrationDownloadLinks {
    private val candidate =
        Regex(
            "(?:^|[\\s`\"'(<\\[{])" +
                "(/integrations/(?:google|microsoft)/downloads/[A-Za-z0-9_-]{32})" +
                "(?=$|[\\s`\"')>\\]}]|[.,;](?=\\s|$))",
        )

    fun paths(value: String): List<String> =
        candidate
            .findAll(value)
            .map { it.groupValues[1] }
            .filter { GoogleDownloadLink.id(it) != null || MicrosoftDownloadLink.id(it) != null }
            .distinct()
            .toList()
}
