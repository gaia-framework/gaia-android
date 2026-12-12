package com.gaiaframework.gaia.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.gaiaframework.gaia.core.model.SavedImageReference

val LocalGeneratedImageTools = staticCompositionLocalOf<@Composable (SavedImageReference) -> Unit> { {} }
val LocalOpenSavedMedia = staticCompositionLocalOf<((String) -> Unit)?> { null }
