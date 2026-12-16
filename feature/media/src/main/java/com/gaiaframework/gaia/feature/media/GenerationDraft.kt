package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.model.GenerationCapabilities
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.GenerationRequest
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.VideoReference

internal data class SourceChoice(
    val item: MediaItem,
    val role: String,
)

internal data class GenerationDraft(
    val model: GenerationModel,
    val mode: String = "generate",
    val prompt: String = "",
    val sources: List<SourceChoice> = emptyList(),
    val size: String = "",
    val quality: String = "",
    val format: String = "",
    val background: String = "",
    val ratio: String = "adaptive".takeIf { it in model.capabilities.aspectRatios }.orEmpty(),
    val resolution: String = "480p".takeIf { it in model.capabilities.resolutions }.orEmpty(),
    val duration: Int? = null,
    val renderMode: String = "quality".takeIf { it in model.capabilities.renderModes }.orEmpty(),
    val audio: Boolean = true,
) {
    val caps: GenerationCapabilities get() = model.capabilities
    val frames get() = mode == "frames"
    val imageOperation get() = mode in caps.sourceOperations
    val fixedRatio get() =
        frames &&
            (
                caps.singleFrame &&
                    !caps.startFrameOnly ||
                    listOf("minimax/", "vidu/", "ideogram/").any(model.id::startsWith)
            )
    val preserveDuration get() = mode == "edit" && caps.editPreservesDuration
    val adaptiveRatio get() =
        frames &&
            caps.referenceLimits != null &&
            !caps.startFrameOnly ||
            preserveDuration ||
            mode == "extend" &&
            caps.extensionVideoOnly

    fun durations(): List<Int> {
        val range = caps.durationSeconds[if (frames || sources.isNotEmpty()) "imageToVideo" else "textToVideo"]
        val values = range?.allowedValues ?: ((range?.min ?: 2)..(range?.max ?: caps.maxDuration ?: 2).coerceAtMost(600)).toList()
        return if (caps.automaticDuration || range == null) listOf(-1) + values else values
    }

    val referencePickerAvailable get() = imageOperation || sources.isNotEmpty() || listOf("image", "video", "audio").any(::canAdd)

    private val onlyVideo get() = mode == "extend" && caps.extensionVideoOnly

    fun canAdd(type: String): Boolean =
        when {
            imageOperation -> type == "image" && sources.isEmpty()
            sources.size >= caps.maxReferences -> false
            frames -> type == "image" && sources.size < frameLimit()
            onlyVideo && type != "video" -> false
            else -> sources.count { it.item.type == type } < referenceLimit(type)
        }

    private fun frameLimit() = if (caps.singleFrame) 1 else 2

    private fun referenceLimit(type: String): Int =
        when (type) {
            "image" -> if (caps.referenceImages) caps.referenceLimits?.maxImages ?: caps.maxReferences else 0
            "video" -> caps.referenceLimits?.maxVideos ?: 0
            "audio" -> caps.referenceLimits?.maxAudio ?: 0
            else -> 0
        }

    fun canAdd(item: MediaItem): Boolean = canAdd(item.type) && (frames || sources.none { it.item.id == item.id })

    fun add(item: MediaItem): GenerationDraft {
        if (!canAdd(item)) return this
        val role =
            if (!frames) {
                "reference"
            } else if (sources.any { it.role == "firstFrame" }) {
                "lastFrame"
            } else {
                "firstFrame"
            }
        return copy(sources = sources + SourceChoice(item, role))
    }

    fun request(kind: String): GenerationRequest? {
        if (prompt.isBlank() && !imageOperation) return null
        val request = GenerationRequest(model.id, if (mode == "upscale") "Upscale image" else prompt.trim())
        return when (kind) {
            "image" -> imageRequest(request)
            "video" -> videoRequest(request)
            "music" -> musicRequest(request)
            else -> null
        }
    }

    private fun imageRequest(request: GenerationRequest): GenerationRequest? {
        if (imageOperation && sources.singleOrNull() == null) return null
        return request.copy(
            operation = mode.takeIf { imageOperation },
            sourceMediaId = sources.singleOrNull()?.item?.id,
            size = if (mode == "upscale") size.ifBlank { upscaleSizes().first() } else size.ifBlank { null },
            quality = quality.ifBlank { null },
            outputFormat = format.ifBlank { null },
            background = background.ifBlank { null },
        )
    }

    private fun validFrames(): Boolean {
        val roles = sources.map { it.role }
        val validStart = caps.referenceLimits?.standaloneLastFrame == true || "firstFrame" in roles
        return roles.isNotEmpty() && roles.distinct().size == roles.size && validStart
    }

    private fun videoRequest(request: GenerationRequest): GenerationRequest? {
        if (frames && !validFrames()) return null
        if (mode in listOf("edit", "extend") && sources.none { it.item.type == "video" }) return null
        return request.copy(
            operation = mode.takeIf { it == "edit" || it == "extend" },
            duration = outputDuration(),
            audio = audio.takeIf { caps.outputAudio },
            renderMode = renderMode.takeIf { it in caps.renderModes },
            aspectRatio = outputRatio(),
            resolution = resolution.takeIf { it in caps.resolutions },
            references = sources.map { VideoReference(it.item.id, it.role) }.ifEmpty { null },
        )
    }

    private fun outputDuration() =
        when {
            !caps.durationControl -> null
            preserveDuration -> -1
            else -> chosenDuration()
        }

    private fun outputRatio() =
        when {
            fixedRatio -> null
            adaptiveRatio -> "adaptive"
            else -> ratio.takeIf { it in caps.aspectRatios }
        }

    fun chosenDuration(): Int? {
        val options = durations()
        return duration?.takeIf { it in options } ?: options.firstOrNull { it == -1 }
            ?: caps.durationSeconds[
                if (frames ||
                    sources.isNotEmpty()
                ) {
                    "imageToVideo"
                } else {
                    "textToVideo"
                },
            ]?.default?.takeIf { it in options }
            ?: options.firstOrNull()
    }

    fun upscaleSizes(): List<String> = caps.upscaleSizes?.takeIf { it.isNotEmpty() } ?: listOf("2048x2048", "4096x4096", "8192x8192")
}
