package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.network.dto.MediaDto
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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
    val metadata = value.metadata as? JsonObject
    val music = value.type == "audio" && metadata?.flag("music") == true
    return MediaItem(
        id = value.id,
        name =
            value.fileName.ifBlank {
                listOf(value.type.replaceFirstChar(Char::uppercase), format?.uppercase()).filterNotNull().joinToString(" · ")
            },
        type = value.type,
        previewUrl = preview,
        createdAt = value.createdAt,
        format = if (music && format == "mpeg") "mp3" else format,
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
        music = music,
        editable = music && metadata.flag("editable"),
        songText = if (music) metadata.text("songText") else null,
        songTitle = if (music) metadata.text("songTitle") else null,
    )
}

private fun JsonObject.flag(key: String): Boolean = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull == true

private fun JsonObject.text(key: String): String? =
    (get(key) as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.trim()
        ?.takeIf(String::isNotEmpty)
