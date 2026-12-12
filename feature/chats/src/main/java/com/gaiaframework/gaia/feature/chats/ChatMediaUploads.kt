package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ChatMediaUploads
import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadReceipt
import com.gaiaframework.gaia.core.model.ChatUploadSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.Base64
import java.util.UUID

internal fun ChatsUiState.supportsUpload(kind: String): Boolean =
    when (kind) {
        "video" -> inputLimits?.maxVideoUploadBytes != null
        "audio" -> inputLimits?.maxAudioUploadBytes != null && inputLimits?.uploadPartBytes != null
        else -> false
    }

internal val ChatsUiState.pendingUploadCount: Int
    get() = attachments.count { it.mediaId == null && (it.uploadSource != null || supportsUpload(attachmentKind(it.mimeType))) }

internal val ChatsUiState.uploadingMedia: Boolean
    get() = isSending && activeRunId == null && pendingUploadCount > 0

private val ChatsUiState.hostedVideoLimit: Long?
    get() = videoCapabilities?.maxHostedVideoBytes?.takeIf { chosenVideoExecution == "server" }

private fun ChatsUiState.uploadLimit(kind: String): Long? =
    when (kind) {
        "audio" -> inputLimits?.maxAudioUploadBytes
        "video" -> inputLimits?.maxVideoUploadBytes?.let { minOf(it, hostedVideoLimit ?: it) }
        else -> null
    }

internal fun ChatsUiState.uploadIssue(kinds: List<String>): String? {
    if (videoReview.mode != "auto" && kinds.count { it == "video" } > 1) return "Choose automatic review before adding another video."
    if (audioReview.mode == "range" && kinds.count { it == "audio" } > 1) return "Clear the audio range before adding another clip."
    return attachments.firstNotNullOfOrNull { attachmentIssue(it) }
}

private fun ChatsUiState.attachmentIssue(attachment: ChatImageAttachment): String? {
    val kind = attachmentKind(attachment.mimeType)
    if (attachment.uploadSource != null && !supportsUpload(kind)) {
        return "Choose a model with $kind uploads or remove the selected file."
    }
    return attachment.sizeBytes?.let { sizeIssue(kind, it) }
}

private fun ChatsUiState.sizeIssue(
    kind: String,
    size: Long,
): String? {
    val limit = uploadLimit(kind) ?: return null
    return when {
        size == 0L -> "Choose a nonempty file."
        kind == "video" && size > (hostedVideoLimit ?: Long.MAX_VALUE) ->
            "Provider hosting allows up to ${sizeLabel(limit)} per video. Change processing or choose a smaller video."
        size > limit -> "Each $kind must be at most ${sizeLabel(limit)} for this model."
        else -> null
    }
}

private fun sizeLabel(bytes: Long): String {
    val mib = 1024L * 1024
    return if (bytes % mib == 0L) "${bytes / mib} MiB" else "$bytes bytes"
}

internal fun ChatsUiState.attachment(file: ChatsAction.AddImage): ChatImageAttachment {
    if (supportsUpload(attachmentKind(file.mimeType))) {
        val source = ChatUploadSource(file.name, file.bytes.size.toLong(), file.mimeType, file.audioDurationUs) { file.bytes.inputStream() }
        return source.toAttachment()
    }
    return ChatImageAttachment(
        id = UUID.randomUUID().toString(),
        displayName = file.name,
        mimeType = file.mimeType,
        base64 = Base64.getEncoder().encodeToString(file.bytes),
        audioDurationUs = file.audioDurationUs,
        sizeBytes = file.bytes.size.toLong(),
    )
}

private fun ChatUploadSource.toAttachment() =
    ChatImageAttachment(
        id = UUID.randomUUID().toString(),
        displayName = name,
        mimeType = mimeType,
        base64 = "",
        uploadSource = this,
        audioDurationUs = audioDurationUs,
    )

internal fun ChatsUiState.addUploads(sources: List<ChatUploadSource>): ChatsUiState {
    val next = copy(attachments = attachments + sources.map { it.toAttachment() })
    return next.attachmentLimitIssue()?.let { copy(errorMessage = it) } ?: next
}

internal fun ChatsUiState.removeAttachment(id: String): ChatsUiState {
    val remaining = attachments.filterNot { it.id == id }
    return copy(
        attachments = remaining,
        videoReview = if (remaining.any { it.mimeType == "video/mp4" }) videoReview else MediaReviewDraft(),
        audioReview = if (remaining.any { it.mimeType.startsWith("audio/") }) audioReview else MediaReviewDraft(),
    )
}

internal fun ChatsUiState.withSavedUpload(saved: ChatImageAttachment): ChatsUiState =
    copy(attachments = attachments.map { if (it.id == saved.id) saved else it }, uploadProgress = null)

private fun ChatImageAttachment.inlineSource() =
    ChatUploadSource(displayName, sizeBytes, mimeType, audioDurationUs) {
        Base64.getDecoder().wrap(base64.byteInputStream())
    }

/** Save each GAIA receipt immediately. A retry only needs the remaining local files. */
internal suspend fun ChatsUiState.uploadMedia(
    repository: ChatMediaUploads,
    onProgress: (ChatUploadProgress) -> Unit = {},
    onSaved: (ChatImageAttachment) -> Unit,
): ChatsUiState {
    if (pendingUploadCount == 0) return this
    require(mediaIssue == null) { mediaIssue.orEmpty() }
    val ready =
        attachments.map { attachment ->
            val kind = attachmentKind(attachment.mimeType)
            if (attachment.mediaId != null || !supportsUpload(kind)) return@map attachment
            currentCoroutineContext().ensureActive()
            val source = attachment.uploadSource ?: attachment.inlineSource()
            val limit = checkNotNull(uploadLimit(kind))
            val partBytes = inputLimits?.uploadPartBytes
            val receipt =
                if (partBytes != null) {
                    repository.uploadParts(source, limit, partBytes, onProgress)
                } else {
                    ChatUploadReceipt(repository.uploadVideo(source, limit), source.sizeBytes)
                }
            check(receipt.mediaId.isNotBlank()) { "GAIA did not confirm the upload." }
            attachment.copy(uploadSource = null, base64 = "", mediaId = receipt.mediaId, sizeBytes = receipt.sizeBytes).also(onSaved)
        }
    currentCoroutineContext().ensureActive()
    return copy(attachments = ready)
}
