package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.model.MediaItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun mediaDisplayTime(timestamp: String): String =
    runCatching {
        DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withZone(ZoneId.systemDefault())
            .format(Instant.parse(timestamp))
    }.getOrDefault(timestamp)

private const val LIBRARY_TITLE_LIMIT = 80
private val generatedFilename = Regex("[0-9a-fA-F-]{24,}")

internal fun MediaItem.libraryTitle(): String {
    val generatedName = generatedFilename.matches(name.substringBeforeLast('.'))
    if (type != "video" && !music && !generatedName) return name
    val fallback =
        if (generatedName) {
            listOfNotNull(
                type.replaceFirstChar(Char::uppercase),
                createdAt?.let(::mediaDisplayTime),
            ).joinToString(" · ")
        } else {
            name
        }
    val track = songTitle?.trim()?.takeIf { music && it.isNotEmpty() }
    val title = track ?: prompt?.trim()?.takeIf(String::isNotEmpty) ?: return fallback
    return if (title.length > LIBRARY_TITLE_LIMIT) title.take(LIBRARY_TITLE_LIMIT).trimEnd() + "…" else title
}
