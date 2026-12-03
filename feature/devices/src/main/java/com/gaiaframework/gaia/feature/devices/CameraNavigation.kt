package com.gaiaframework.gaia.feature.devices

import androidx.compose.runtime.Composable
import com.gaiaframework.gaia.core.model.CameraViewerGrant

data class CameraNavigation(
    val back: () -> Unit,
    val media: (String) -> Unit,
    val chat: (String) -> Unit,
    val viewer: @Composable (CameraViewerGrant, () -> Unit) -> Unit,
)
