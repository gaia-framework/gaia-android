package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ChatInputLimits

private const val LEGACY_PHOTOS = 6
private const val LEGACY_CLIP_ATTACHMENTS = 5
private const val LEGACY_PHOTO_ENCODED = 20L * 1024 * 1024
internal const val MAX_CHAT_MEDIA_BYTES = 18 * 1024 * 1024
internal const val MAX_CHAT_MEDIA_ENCODED = 24L * 1024 * 1024

internal fun mediaUrlSize(
    mime: String,
    encodedLength: Long,
): Long = "data:$mime;base64,".length + encodedLength

internal fun attachmentKind(mime: String): String =
    when {
        mime.startsWith("audio/") -> "audio"
        mime == "video/mp4" -> "video"
        else -> "image"
    }

internal val ChatsUiState.hasAudioOrVideo: Boolean
    get() = attachments.any { attachmentKind(it.mimeType) != "image" }

internal val ChatsUiState.inputLimits: ChatInputLimits?
    get() = imageCatalog.chatModels.firstOrNull { it.id == selectedModel }?.inputLimits

internal fun ChatsUiState.remainingAttachments(kind: String): Int {
    val limits = inputLimits
    val hasClips = hasAudioOrVideo || kind != "image"
    val saved = if (kind == "image") savedImages.size else 0
    val count = attachments.count { attachmentKind(it.mimeType) == kind } + saved
    val perKind = limits?.maximumFor(kind)
    val maxTotal = limits?.maxAttachments
    val total =
        when {
            maxTotal != null -> maxTotal - attachments.size - savedImages.size
            hasClips -> LEGACY_CLIP_ATTACHMENTS - attachments.size - savedImages.size
            else -> LEGACY_PHOTOS - attachments.size
        }
    return minOf(total, (perKind ?: Int.MAX_VALUE) - count).coerceAtLeast(0)
}

private fun ChatInputLimits.maximumFor(kind: String): Int? =
    when (kind) {
        "audio" -> maxAudioFiles
        "video" -> maxVideos
        else -> maxImages
    }

/** Count new attachments only. Saved images add to the count but do not repeat their bytes on the wire. */
internal fun ChatsUiState.attachmentLimitIssue(
    adding: List<ChatsAction.AddImage> = emptyList(),
    addingSaved: Boolean = false,
): String? {
    val counts = attachments.map { attachmentKind(it.mimeType) } + adding.map { attachmentKind(it.mimeType) }
    val saved = savedImages.size + if (addingSaved) 1 else 0
    val limits = inputLimits
    val withClips = counts.any { it != "image" }
    return totalIssue(counts.size, saved, limits?.maxAttachments, withClips)
        ?: uploadIssue(counts)
        ?: limits?.checkCounts(counts, saved)
        ?: durationIssue(adding, limits?.maxAudioDurationSeconds)
        ?: inlineSizeIssue(adding, limits?.maxInlineBytes, withClips)
}

private fun totalIssue(
    local: Int,
    saved: Int,
    maximum: Int?,
    hasClips: Boolean,
): String? =
    when {
        maximum != null -> exceeded(local + saved, maximum, "attachment")
        hasClips -> exceeded(local + saved, LEGACY_CLIP_ATTACHMENTS, "attachment")
        local > LEGACY_PHOTOS -> "Select up to $LEGACY_PHOTOS photos."
        else -> null
    }

private fun ChatInputLimits.checkCounts(
    kinds: List<String>,
    saved: Int,
): String? =
    exceeded(kinds.count { it == "image" } + saved, maxImages, "image")
        ?: exceeded(kinds.count { it == "video" }, maxVideos, "video")
        ?: exceeded(kinds.count { it == "audio" }, maxAudioFiles, "audio file")

private fun ChatsUiState.durationIssue(
    adding: List<ChatsAction.AddImage>,
    maxSeconds: Int?,
): String? {
    if (maxSeconds == null) return null
    val durations = attachments.mapNotNull { it.audioDurationUs } + adding.mapNotNull { it.audioDurationUs }
    return if (durations.any { it > maxSeconds * 1_000_000L }) {
        "Choose audio recordings up to $maxSeconds seconds each."
    } else {
        null
    }
}

private fun exceeded(
    count: Int,
    maximum: Int?,
    label: String,
): String? {
    if (maximum == null || count <= maximum) return null
    val unit = if (maximum == 1) label else label + "s"
    return "This model allows up to $maximum $unit per message."
}

private fun ChatsUiState.inlineSizeIssue(
    adding: List<ChatsAction.AddImage>,
    catalogLimit: Long?,
    withClips: Boolean,
): String? {
    val legacyPhotos = catalogLimit == null && !withClips
    val limit = if (legacyPhotos) LEGACY_PHOTO_ENCODED else minOf(catalogLimit ?: Long.MAX_VALUE, MAX_CHAT_MEDIA_ENCODED)

    fun size(
        mime: String,
        length: Long,
    ) = if (legacyPhotos) length else mediaUrlSize(mime, length)
    val existing =
        attachments.filter { it.uploadSource == null && it.mediaId == null && !supportsUpload(attachmentKind(it.mimeType)) }.sumOf {
            size(
                it.mimeType,
                it.base64.length.toLong(),
            )
        }
    val inline = adding.filterNot { supportsUpload(attachmentKind(it.mimeType)) }
    val incoming = inline.sumOf { size(it.mimeType, (it.bytes.size.toLong() + 2) / 3 * 4) }
    return if (existing + incoming > limit) sizeWarning(limit, legacyPhotos) else null
}

private fun sizeWarning(
    limit: Long,
    legacyPhotos: Boolean,
): String =
    when {
        legacyPhotos -> "Selected photos exceed the 15 MiB total upload limit. Remove a photo or choose smaller images."
        limit == MAX_CHAT_MEDIA_ENCODED -> "Use smaller attachments (18 MiB total including all files)."
        else -> "Use smaller attachments. This model allows $limit bytes after encoding."
    }

internal val ChatsUiState.voiceMediaIssue: String?
    get() =
        when {
            hasAudioOrVideo -> "End the voice call or remove the audio and video attachments."
            savedImages.any { it.paintedDraft != null } -> "End the voice call to send this painted selection in chat."
            else -> null
        }

internal fun ChatsUiState.acceptsInput(kind: String): Boolean =
    imageCatalog.chatModels.any { it.id == selectedModel && kind in it.inputModalities }

internal val ChatsUiState.mediaIssue: String?
    get() {
        val media = attachments.map { attachmentKind(it.mimeType) }.filter { it == "audio" || it == "video" }.distinct()
        val unsupported = media.filterNot { acceptsInput(it) }
        return when {
            unsupported.isNotEmpty() -> "Choose a model with ${unsupported.joinToString(" and ")} input or remove those attachments."
            media.isNotEmpty() &&
                savedImages.any {
                    it.paintedDraft != null
                } -> "Clear the painted image selection or remove the audio and video."
            else -> attachmentLimitIssue() ?: reviewIssue ?: audioReviewIssue
        }
    }
