package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.network.dto.MediaDto
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun mapMedia(
    value: MediaDto,
    allowLoopbackHttp: Boolean = false,
): MediaItem {
    val format = value.mimeType.substringAfter('/', missingDelimiterValue = "").takeIf(String::isNotBlank)
    val preview =
        value.signedUrl
            .toHttpUrlOrNull()
            ?.takeIf { ImageDeliveryUrlPolicy.isSafe(it, allowLoopbackHttp) }
            ?.toString()
    return MediaItem(
        id = value.id,
        name =
            value.fileName.ifBlank {
                listOf(value.type.replaceFirstChar(Char::uppercase), format?.uppercase()).filterNotNull().joinToString(" · ")
            },
        type = value.type,
        previewUrl = preview,
        createdAt = value.createdAt,
        format = format,
        status = value.status,
        durationSeconds = value.duration,
        width = value.resolution?.width,
        height = value.resolution?.height,
        fileSize = value.fileSize,
        origin = value.origin,
        prompt = value.prompt,
        generationModel = value.generationModel,
        mimeType = value.mimeType,
        urlExpiresAt = value.signedUrlExpiresAt,
    )
}
