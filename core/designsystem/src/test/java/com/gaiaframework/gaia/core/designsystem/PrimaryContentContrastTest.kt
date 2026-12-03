package com.gaiaframework.gaia.core.designsystem

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PrimaryContentContrastTest {
    @Test fun `readable palettes retain their exact colors`() {
        assertSame(GaiaLightColors, GaiaLightColors.withReadablePrimaryContent())
        assertSame(GaiaDarkColors, GaiaDarkColors.withReadablePrimaryContent())
    }

    @Test fun `low contrast system primary keeps its accent and changes only content`() {
        val system = GaiaLightColors.copy(primary = Color(0xFF387AFF), onPrimary = Color(0xFFFCFCFF))
        val corrected = system.withReadablePrimaryContent()
        assertEquals(system.primary, corrected.primary)
        assertEquals(Color.Black, corrected.onPrimary)
        assertEquals(system.primaryContainer, corrected.primaryContainer)
        assertEquals(system.surface, corrected.surface)
    }

    @Test fun `dark primary gets light content when both supplied colors are dark`() {
        val system = GaiaDarkColors.copy(primary = Color(0xFF102039), onPrimary = Color(0xFF203149))
        val corrected = system.withReadablePrimaryContent()
        assertEquals(system.primary, corrected.primary)
        assertEquals(Color.White, corrected.onPrimary)
    }
}
