package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme

@Composable
internal fun ParityTestSurface(
    dark: Boolean,
    scale: Float,
    content: @Composable () -> Unit,
) {
    GaiaTheme(darkTheme = dark, dynamicColor = false) {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
            Box(Modifier.width(360.dp)) { content() }
        }
    }
}
