package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.GenerationCapabilities
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.GenerationRequest
import com.gaiaframework.gaia.core.model.MediaItem

internal const val MUSIC_PROMPT_LIMIT = 8000
internal val musicMimeTypes = setOf("audio/mpeg", "audio/wav", "audio/mp3", "audio/x-wav", "audio/wave")

internal val GenerationCapabilities.musicFormats: List<String>
    get() = formats.filter { it == "mp3" || it == "wav" }.distinct()

internal val GenerationCapabilities.canUploadMusic: Boolean
    get() = audioReference && (maxReferenceBytes ?: 0L) > 0 && (uploadPartBytes ?: 0) > 0

internal fun GenerationCapabilities.validReference(
    mime: String?,
    seconds: Double?,
    bytes: Long?,
): Boolean {
    if (!audioReference || mime !in musicMimeTypes) return false
    if (bytes != null && bytes !in 1L..(maxReferenceBytes ?: Long.MAX_VALUE)) return false

    val minimum = minReferenceSeconds ?: 0
    val maximum = maxReferenceSeconds ?: Int.MAX_VALUE
    return seconds == null || seconds in minimum.toDouble()..maximum.toDouble()
}

internal fun GenerationCapabilities.acceptsUpload(source: ChatUploadSource) =
    canUploadMusic && validReference(source.mimeType, source.audioDurationUs?.div(1_000_000.0), source.sizeBytes)

internal fun CreationState.withMusicProgress(progress: ChatUploadProgress): CreationState {
    if (kind != "music" || !savingUploads) return this
    val fraction = progress.totalBytes?.takeIf { it > 0 }?.let { (progress.processedBytes.toFloat() / it).coerceIn(0f, 1f) }
    // Expose progress via the accessible progress bar rather than announcing every chunk.
    return copy(
        message = if (progress.hashing) "Checking audio…" else "Uploading audio…",
        audioProgress = fraction,
    )
}

private val MediaItem.isReadyAudio get() = type == "audio" && status == "ready" && id.isNotBlank()

internal fun GenerationModel.acceptsTrack(
    mode: String,
    item: MediaItem,
): Boolean {
    if (!item.isReadyAudio) return false
    return when (mode) {
        "edit" -> capabilities.editing && item.music && item.editable && item.generationModel == id
        "reference" -> capabilities.validReference(item.mimeType, item.durationSeconds, item.fileSize)
        else -> false
    }
}

internal fun GenerationDraft.musicRequest(request: GenerationRequest): GenerationRequest? {
    val selectedFormat = format.ifEmpty { caps.musicFormats.firstOrNull().orEmpty() }
    if (prompt.length > MUSIC_PROMPT_LIMIT || request.prompt.isBlank() || selectedFormat !in caps.musicFormats) return null
    val output = request.copy(format = selectedFormat)
    if (mode == "generate") return output.takeIf { sources.isEmpty() }

    val input = sources.singleOrNull()?.item?.takeIf { model.acceptsTrack(mode, it) } ?: return null
    return when (mode) {
        "edit" -> output.copy(editMediaId = input.id)
        "reference" -> output.copy(referenceMediaId = input.id)
        else -> null
    }
}

internal fun CreationState.editModel(item: MediaItem): GenerationModel? =
    catalogs["music"].orEmpty().firstOrNull { it.acceptsTrack("edit", item) }

internal fun GenerationDraft.withTrack(item: MediaItem): GenerationDraft = copy(sources = listOf(SourceChoice(item, mode)))

internal fun musicFailure(error: GaiaServiceException): String =
    when (error.statusCode) {
        400, 422 -> "Check the prompt and the selected audio. Uploaded references must be instrumental."
        401 -> "Check your sign-in and the connected music provider."
        403 -> "You do not have access to this track or model."
        404, 409, 410 -> "The track or its editing session is unavailable. Choose another source."
        413 -> "Choose a smaller recording."
        429 -> "The music service is busy. Check your library before trying again."
        else -> "Could not confirm the result. Check your library before generating again."
    }
