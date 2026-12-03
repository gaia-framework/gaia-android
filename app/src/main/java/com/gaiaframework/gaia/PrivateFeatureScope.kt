package com.gaiaframework.gaia

import androidx.compose.runtime.staticCompositionLocalOf
import com.gaiaframework.gaia.core.model.AuthSessionState

/** New private features must not reuse an activity ViewModel across authorization sessions. */
internal val LocalPrivateFeatureScope = staticCompositionLocalOf { "signed-out" }

internal fun privateFeatureScope(state: AuthSessionState): String =
    (state as? AuthSessionState.SignedIn)?.let { it.authorizationSessionId.ifBlank { "session-${it.generation}" } } ?: "signed-out"
