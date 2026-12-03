package com.gaiaframework.gaia

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import com.gaiaframework.gaia.core.ui.R as UiResources

/** Uses the device's actual system palette; API 26 exercises the GAIA fallback. */
class ThemeContrastPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightSystemPaletteKeepsTextReadable() = contrast(false)

    @Test fun darkSystemPaletteKeepsTextReadable() = contrast(true)

    private fun contrast(dark: Boolean) {
        val failures = mutableListOf<String>()
        compose.setContent {
            GaiaTheme(darkTheme = dark) {
                with(MaterialTheme.colorScheme) {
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
                        surfaceContainerLow to onSurface,
                        surfaceContainerHigh to onSurface,
                        surfaceContainerHighest to onSurface,
                        surfaceVariant to onSurfaceVariant,
                        inverseSurface to inverseOnSurface,
                    ).forEachIndexed { index, (background, foreground) ->
                        val ratio =
                            (maxOf(background.luminance(), foreground.luminance()) + 0.05f) /
                                (minOf(background.luminance(), foreground.luminance()) + 0.05f)
                        if (ratio < 4.5f) failures += "pair $index: $ratio ($background / $foreground)"
                    }
                }
            }
        }
        compose.waitForIdle()
        assertTrue("${if (dark) "dark" else "light"} contrast failures: $failures", failures.isEmpty())
    }

    @Test fun selectedAttachmentCountUsesAndroidPlurals() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        assertEquals("1 attachment selected", resources.getQuantityString(UiResources.plurals.gaia_ui_attachments_selected, 1, 1))
        assertEquals("2 attachments selected", resources.getQuantityString(UiResources.plurals.gaia_ui_attachments_selected, 2, 2))
    }
}
