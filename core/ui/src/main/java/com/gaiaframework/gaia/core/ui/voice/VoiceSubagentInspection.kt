package com.gaiaframework.gaia.core.ui.voice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

data class VoiceSubagentInspection(
    val sessionId: String,
    val conversationId: String,
    val parentRunId: String,
)

/** The app composes feature implementations. Shared voice UI never imports a chat feature. */
val LocalVoiceSubagentInspector = staticCompositionLocalOf<(@Composable (VoiceSubagentInspection, () -> Unit) -> Unit)?> { null }

/** Opaque authorization lifetime supplied by app composition; never a token or user content. */
val LocalSubagentAuthorizationScope = staticCompositionLocalOf { "fixture" }
