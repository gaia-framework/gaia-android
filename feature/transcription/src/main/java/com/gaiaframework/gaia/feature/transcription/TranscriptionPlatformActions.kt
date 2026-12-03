package com.gaiaframework.gaia.feature.transcription

/** Android-specific permission, import and export launchers are supplied by the app. */
data class TranscriptionPlatformActions(
    val importAudio: () -> Unit,
    val microphone: (TranscriptionAction) -> Unit,
    val export: (Boolean) -> Unit,
)
