package com.gaiaframework.gaia.feature.memory.identity

import com.gaiaframework.gaia.core.model.IdentityKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun IdentityKind.label() = name.lowercase().replaceFirstChar(Char::uppercase)

internal fun identityDate(value: String): String =
    runCatching {
        DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withZone(ZoneId.systemDefault())
            .format(Instant.parse(value))
    }.getOrDefault(value)
