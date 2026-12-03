package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.TranscriptionAudio
import com.gaiaframework.gaia.core.model.TranscriptionModel
import com.gaiaframework.gaia.core.model.TranscriptionOptions

fun TranscriptionModel.validate(options: TranscriptionOptions): String? {
    if (options.model != id) return "Select an available transcription model."
    return validateLanguage(options) ?: validateLanguageFormat(options) ?: validateAnnotations(options)
}

private fun TranscriptionModel.validateLanguage(options: TranscriptionOptions): String? =
    when {
        languageHintMode == "single" && options.languages.orEmpty().size > 1 -> "This model accepts one language hint."
        options.keywords.orEmpty().size > (maxKeywords ?: Int.MAX_VALUE) -> "Reduce the number of keywords for this model."
        languages.isNotEmpty() && options.languages.orEmpty().any { hint -> languages.none { it.code == hint } } ->
            "Choose a language supported by this model."
        else -> null
    }

private fun TranscriptionModel.validateLanguageFormat(options: TranscriptionOptions): String? =
    if (languageHintFormat == "bcp47" && options.languages.orEmpty().any { !LANGUAGE_CODE.matches(it) }) {
        "Use language codes such as en or en-US."
    } else {
        null
    }

private val LANGUAGE_CODE = Regex("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8})*")

private fun TranscriptionModel.validateAnnotations(options: TranscriptionOptions): String? =
    when {
        diarizationRequiresTimestamps && options.diarization == true && options.timestamps != true ->
            "Speaker labels require timestamps for this model."
        annotationExcludesKeywords && options.annotated && !options.keywords.isNullOrEmpty() ->
            "Remove keywords when using timestamps or speaker labels with this model."
        else -> null
    }

private val TranscriptionOptions.annotated: Boolean get() = timestamps == true || diarization == true

fun TranscriptionModel.validateAudio(
    audio: TranscriptionAudio,
    annotated: Boolean = false,
): String? =
    when {
        audio.byteCount == 0 -> "Choose a nonempty audio file."
        audio.byteCount > (maxUploadBytes ?: MAX_AUDIO_BYTES) -> "The audio exceeds this model's upload limit."
        formats.isNotEmpty() && audio.name.substringAfterLast('.', "").lowercase() !in formats ->
            "This model does not support that audio format."
        else -> validateDuration(audio.durationSeconds, annotated)
    }

private fun TranscriptionModel.validateDuration(
    duration: Double?,
    annotated: Boolean,
): String? {
    if (duration == null) return null
    if (duration > (maxAudioSeconds ?: Double.MAX_VALUE)) return "The audio exceeds this model's duration limit."
    return if (annotated && duration > (maxAnnotatedAudioSeconds ?: Double.MAX_VALUE)) {
        "The audio exceeds this model's duration limit for timestamps or speaker labels."
    } else {
        null
    }
}

const val MAX_AUDIO_BYTES = 64L * 1_024 * 1_024
