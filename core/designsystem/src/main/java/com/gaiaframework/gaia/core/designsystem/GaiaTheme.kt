package com.gaiaframework.gaia.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val GaiaCyan = Color(0xFF20C9DF)
private val GaiaMidnight = Color(0xFF07182F)
private val GaiaInk = Color(0xFF0C1A33)
private val GaiaIce = Color(0xFFF6FAFC)

internal val GaiaLightColors =
    lightColorScheme(
        primary = Color(0xFF006874),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF97F0FF),
        onPrimaryContainer = Color(0xFF001F24),
        inversePrimary = Color(0xFF4FD8ED),
        secondary = Color(0xFF5E4CC7),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE6DEFF),
        onSecondaryContainer = Color(0xFF1B0D61),
        tertiary = Color(0xFF5944C6),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE8DEFF),
        onTertiaryContainer = Color(0xFF1B0D61),
        background = GaiaIce,
        onBackground = GaiaInk,
        surface = GaiaIce,
        onSurface = GaiaInk,
        surfaceVariant = Color(0xFFDAE4E8),
        onSurfaceVariant = Color(0xFF3F494C),
        surfaceTint = Color(0xFF006874),
        inverseSurface = GaiaInk,
        inverseOnSurface = Color(0xFFEDF2F4),
        error = Color(0xFFBA1A1A),
        onError = Color.White,
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF6F797D),
        outlineVariant = Color(0xFFBEC8CC),
        scrim = Color.Black,
        surfaceBright = GaiaIce,
        surfaceDim = Color(0xFFD5DBDE),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFEFF4F6),
        surfaceContainer = Color(0xFFE9EEF1),
        surfaceContainerHigh = Color(0xFFE3E9EC),
        surfaceContainerHighest = Color(0xFFDDE3E6),
    )

internal val GaiaDarkColors =
    darkColorScheme(
        primary = GaiaCyan,
        onPrimary = Color(0xFF00363D),
        primaryContainer = Color(0xFF004F58),
        onPrimaryContainer = Color(0xFF8CF2FF),
        inversePrimary = Color(0xFF006874),
        secondary = Color(0xFFC9BFFF),
        onSecondary = Color(0xFF302275),
        secondaryContainer = Color(0xFF47378F),
        onSecondaryContainer = Color(0xFFE7DEFF),
        tertiary = Color(0xFFD1C4FF),
        onTertiary = Color(0xFF312376),
        tertiaryContainer = Color(0xFF493B90),
        onTertiaryContainer = Color(0xFFE8DEFF),
        background = GaiaMidnight,
        onBackground = Color(0xFFDDE3EA),
        surface = GaiaMidnight,
        onSurface = Color(0xFFDDE3EA),
        surfaceVariant = Color(0xFF414A57),
        onSurfaceVariant = Color(0xFFC1C7D0),
        surfaceTint = GaiaCyan,
        inverseSurface = Color(0xFFDDE3EA),
        inverseOnSurface = Color(0xFF243142),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF8B949E),
        outlineVariant = Color(0xFF414A57),
        scrim = Color.Black,
        surfaceBright = Color(0xFF2B3C55),
        surfaceDim = GaiaMidnight,
        surfaceContainerLowest = Color(0xFF031020),
        surfaceContainerLow = GaiaInk,
        surfaceContainer = Color(0xFF102039),
        surfaceContainerHigh = Color(0xFF172840),
        surfaceContainerHighest = Color(0xFF203149),
    )

@Composable
fun GaiaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors =
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme ->
                dynamicDarkColorScheme(
                    context,
                ).withReadablePrimaryContent()
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context).withReadablePrimaryContent()
            darkTheme -> GaiaDarkColors
            else -> GaiaLightColors
        }
    MaterialTheme(colorScheme = colors, typography = GaiaTypography, shapes = GaiaShapes, content = content)
}
