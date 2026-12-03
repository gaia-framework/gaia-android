package com.gaiaframework.gaia.feature.transcription

sealed interface TranscriptionAction {
    data object Refresh : TranscriptionAction

    data class Edit(
        val form: TranscriptionForm,
    ) : TranscriptionAction

    data class Import(
        val reference: String,
    ) : TranscriptionAction

    data object Record : TranscriptionAction

    data object Start : TranscriptionAction

    data object Stop : TranscriptionAction

    data object Commit : TranscriptionAction

    data object Cancel : TranscriptionAction

    data class PlatformError(
        val message: String,
    ) : TranscriptionAction
}
