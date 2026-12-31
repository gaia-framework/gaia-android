package com.gaiaframework.code.media

import kotlinx.serialization.Serializable

private val attachmentId = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

/** Only this reference is returned with a turn. The device's source URI remains private. */
@Serializable
data class CodeAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Int,
) {
    val kind: String get() = mimeType.substringBefore('/')

    val valid: Boolean
        get() =
            attachmentId.matches(id) &&
                name.length in 1..180 &&
                name == name.trim() &&
                name.none { it.isISOControl() || it == '\\' || it == '/' } &&
                size in 1..byteLimit(mimeType)

    companion object {
        const val MAX_FILES = 20
        const val MAX_BYTES = 128 * 1024 * 1024

        fun byteLimit(mimeType: String): Int =
            when (mimeType) {
                "image/jpeg", "image/png", "image/webp" -> 20 * 1024 * 1024
                "audio/wav", "audio/mpeg", "audio/mp4" -> 32 * 1024 * 1024
                "video/mp4" -> MAX_BYTES
                else -> 0
            }
    }
}

internal fun List<String>.checkedIds(): List<String>? {
    require(size <= CodeAttachment.MAX_FILES && distinct().size == size && all(attachmentId::matches))
    return takeIf { it.isNotEmpty() }
}
