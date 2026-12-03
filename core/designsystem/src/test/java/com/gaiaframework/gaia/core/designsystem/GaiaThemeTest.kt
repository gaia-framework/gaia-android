package com.gaiaframework.gaia.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GaiaThemeTest {
    @Test
    fun `fallback schemes retain GAIA brand surfaces`() {
        assertEquals(Color(0xFFF6FAFC), GaiaLightColors.background)
        assertEquals(Color(0xFF07182F), GaiaDarkColors.background)
        assertEquals(Color(0xFF20C9DF), GaiaDarkColors.primary)
        assertEquals(Color(0xFF0C1A33), GaiaDarkColors.surfaceContainerLow)
    }

    @Test
    fun `fallback schemes keep primary and background text accessible`() {
        listOf(GaiaLightColors, GaiaDarkColors).forEach(::assertSchemeContrast)
    }

    private fun assertSchemeContrast(colors: ColorScheme) {
        with(colors) {
            listOf(
                primary to onPrimary,
                primaryContainer to onPrimaryContainer,
                secondary to onSecondary,
                secondaryContainer to onSecondaryContainer,
                tertiary to onTertiary,
                tertiaryContainer to onTertiaryContainer,
                error to onError,
                errorContainer to onErrorContainer,
                background to onBackground,
                surface to onSurface,
                surfaceVariant to onSurfaceVariant,
                inverseSurface to inverseOnSurface,
                surfaceContainerLowest to onSurface,
                surfaceContainerLow to onSurface,
                surfaceContainer to onSurface,
                surfaceContainerHigh to onSurface,
                surfaceContainerHighest to onSurface,
                surfaceBright to onSurface,
                surfaceDim to onSurface,
            ).forEach { (background, foreground) -> assertContrast(background, foreground) }
        }
    }

    private fun assertContrast(
        background: Color,
        foreground: Color,
    ) {
        val lighter = maxOf(background.luminance(), foreground.luminance())
        val darker = minOf(background.luminance(), foreground.luminance())
        val ratio = (lighter + 0.05f) / (darker + 0.05f)
        assertTrue("Expected WCAG AA contrast but was $ratio", ratio >= 4.5f)
    }
}
