package com.gaiaframework.gaia.feature.transcription

import com.gaiaframework.gaia.core.domain.features.validate
import com.gaiaframework.gaia.core.domain.features.validateAudio
import com.gaiaframework.gaia.core.model.TranscriptionAudio
import com.gaiaframework.gaia.core.model.TranscriptionCapabilities
import com.gaiaframework.gaia.core.model.TranscriptionModel
import com.gaiaframework.gaia.core.model.TranscriptionOptions
import com.gaiaframework.gaia.core.model.TranscriptionResult

enum class TranscriptPhase { Idle, Importing, Recording, Connecting, Listening, Transcribing, Finalizing, Completed, Incomplete }

data class TranscriptionForm(
    val live: Boolean = false,
    val modelId: String = "",
    val prompt: String = "",
    val keywords: String = "",
    val languages: String = "",
    val smart: Boolean = false,
    val diarization: Boolean = false,
    val timestamps: Boolean = false,
    val streamFile: Boolean = true,
    val microphone: Boolean = true,
    val delay: String = "",
    val turnDetection: String = "",
) {
    override fun toString(): String = "TranscriptionForm(<redacted>)"
}

data class TranscriptionUiState(
    val capabilities: TranscriptionCapabilities? = null,
    val loading: Boolean = true,
    val form: TranscriptionForm = TranscriptionForm(),
    val audio: TranscriptionAudio? = null,
    val result: TranscriptionResult = TranscriptionResult(),
    val provisional: Boolean = false,
    val provisionalText: String = "",
    val resultModelId: String? = null,
    val resultLive: Boolean = false,
    val phase: TranscriptPhase = TranscriptPhase.Idle,
    val elapsedSeconds: Long = 0,
    val error: String? = null,
) {
    val busy: Boolean get() = phase in ACTIVE_PHASES
    val models: List<TranscriptionModel> get() =
        capabilities?.models.orEmpty().filter {
            if (form.live) "live" in it.modes else it.modes.any { mode -> mode in setOf("file", "file-stream") }
        }
    val model: TranscriptionModel? get() = models.firstOrNull { it.id == form.modelId }

    val requiresCompletedFile: Boolean get() =
        model?.annotationsRequireCompletedFile == true && (form.timestamps || form.diarization)

    override fun toString(): String = "TranscriptionUiState(phase=$phase)"
}

internal val ACTIVE_PHASES =
    setOf(
        TranscriptPhase.Importing,
        TranscriptPhase.Recording,
        TranscriptPhase.Connecting,
        TranscriptPhase.Listening,
        TranscriptPhase.Transcribing,
        TranscriptPhase.Finalizing,
    )

internal fun TranscriptionUiState.options(): TranscriptionOptions {
    val supported = model?.settings.orEmpty()

    fun text(
        key: String,
        value: String,
    ) = value.trim().takeIf { key in supported && it.isNotEmpty() }

    fun list(
        key: String,
        value: String,
    ) = text(key, value)
        ?.split(',')
        ?.map(String::trim)
        ?.filter(String::isNotEmpty)
        ?.distinct()
    return TranscriptionOptions(
        model = form.modelId,
        prompt = text("prompt", form.prompt),
        keywords = list("keywords", form.keywords),
        languages = list("languages", form.languages),
        mode =
            if ("mode" in supported) {
                if (form.smart) {
                    "smart"
                } else {
                    "verbatim"
                }
            } else {
                null
            },
        diarization = form.diarization.takeIf { "diarization" in supported },
        timestamps = form.timestamps.takeIf { "timestamps" in supported },
        delay = form.delay.takeIf { form.live && it in model?.delays.orEmpty() },
        turnDetection = form.turnDetection.takeIf { form.live && it in model?.turnDetections.orEmpty() },
    )
}

internal fun TranscriptionUiState.validationError(): String? {
    val selected = model ?: return "Select an available transcription model."
    val options = options()
    val error = selected.validate(options)
    if (error != null || (form.live && form.microphone)) return error
    val file = audio ?: return "Choose or record an audio file first."
    return selected.validateAudio(file, options.diarization == true || options.timestamps == true)
}
