package com.gaiaframework.gaia.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Scoped to destination content so that the system shell and specialty viewers retain their own treatments. */
@Composable
fun GaiaPageTheme(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val surfaces =
        remember(scheme) {
            val raised = if (scheme.surface.luminance() > 0.5f) scheme.surfaceContainerLowest else scheme.surfaceContainer
            scheme.copy(surfaceContainerLow = raised)
        }
    MaterialTheme(colorScheme = surfaces, typography = PageTypography, shapes = PageShapes, content = content)
}

private val PageTypography =
    with(GaiaTypography) {
        copy(
            displaySmall = displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
            headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
            headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
            titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
            titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
            titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
            labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
        )
    }

private val PageShapes =
    GaiaShapes.copy(
        extraSmall = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
    )

@Composable
fun GaiaHeading(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        title,
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineMedium,
    )
}

@Composable
fun GaiaIconTile(
    image: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    Surface(modifier = modifier, shape = MaterialTheme.shapes.small, color = tint.copy(alpha = 0.11f)) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(image, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
fun GaiaMark(modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.gaia_app_icon),
        contentDescription = null,
        modifier = modifier.clip(MaterialTheme.shapes.medium),
    )
}
