package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.TranscriptSegment
import com.gaiaframework.gaia.core.model.TranscriptionCapabilities
import com.gaiaframework.gaia.core.model.TranscriptionLanguage
import com.gaiaframework.gaia.core.model.TranscriptionLimits
import com.gaiaframework.gaia.core.model.TranscriptionModel
import com.gaiaframework.gaia.core.model.TranscriptionResult
import com.gaiaframework.gaia.core.network.dto.TranscriptSegmentDto
import com.gaiaframework.gaia.core.network.dto.TranscriptionCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.TranscriptionModelDto
import com.gaiaframework.gaia.core.network.dto.TranscriptionResultDto

internal fun TranscriptionCapabilitiesDto.model() =
    TranscriptionCapabilities(
        models =
            providers
                .filter { it.configured }
                .flatMap { it.models }
                .map { it.model() }
                .distinctBy { it.id },
        fileDefault = defaults.file,
        liveDefault = defaults.live,
        limits = TranscriptionLimits(limits.sessionMs, limits.idleMs, limits.finalizationMs, limits.maxFrameBytes),
    )

private fun TranscriptionModelDto.model() =
    TranscriptionModel(
        id = id,
        displayName = displayName,
        modes = modes,
        settings = settings,
        formats = formats,
        maxUploadBytes = maxUploadBytes,
        languageHintMode = languageHintMode,
        languageHintFormat = languageHintFormat,
        maxKeywords = maxKeywords,
        maxAudioSeconds = maxAudioSeconds,
        maxAnnotatedAudioSeconds = maxAnnotatedAudioSeconds,
        maxSessionMs = maxSessionMs,
        diarizationRequiresTimestamps = diarizationRequiresTimestamps,
        annotationExcludesKeywords = annotationExcludesKeywords,
        timestampGranularity = timestampGranularity,
        annotationsRequireCompletedFile = annotationsRequireCompletedFile,
        languages = supportedLanguages.map { TranscriptionLanguage(it.code, it.name) },
        delays = delays,
        liveBehavior = liveBehavior,
        turnDetections = turnDetections,
    )

internal fun TranscriptionResultDto.model() =
    TranscriptionResult(
        text,
        segments.map {
            it.model()
        },
        languages.map { it.code },
        words.map { it.model() },
    )

private fun TranscriptSegmentDto.model() = TranscriptSegment(id, text, speaker, startSeconds, endSeconds)
