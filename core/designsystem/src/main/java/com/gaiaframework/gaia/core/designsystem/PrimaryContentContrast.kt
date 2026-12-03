package com.gaiaframework.gaia.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** Some system palettes supply a primary/content pair below normal-text contrast. */
internal fun ColorScheme.withReadablePrimaryContent(): ColorScheme {
    val background = primary.luminance()
    val foreground = onPrimary.luminance()
    val contrast = (maxOf(background, foreground) + 0.05f) / (minOf(background, foreground) + 0.05f)
    if (contrast >= 4.5f) return this

    val blackContrast = (background + 0.05f) / 0.05f
    val whiteContrast = 1.05f / (background + 0.05f)
    return copy(onPrimary = if (blackContrast >= whiteContrast) Color.Black else Color.White)
}
