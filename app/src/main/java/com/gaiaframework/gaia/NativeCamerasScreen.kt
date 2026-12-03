package com.gaiaframework.gaia

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.gaiaframework.gaia.core.realtime.camera.CameraViewerFactory
import com.gaiaframework.gaia.feature.devices.CameraNavigation
import com.gaiaframework.gaia.feature.devices.CameraViewModel
import com.gaiaframework.gaia.feature.devices.CamerasScreen

internal val LocalCameraViewerFactory = staticCompositionLocalOf<CameraViewerFactory?> { null }

@Composable
internal fun NativeCamerasScreen(
    deviceId: String?,
    navigate: (String) -> Unit,
) {
    val viewModel: CameraViewModel = hiltViewModel(key = "cameras:${LocalPrivateFeatureScope.current}:${deviceId.orEmpty()}")
    val factory = LocalCameraViewerFactory.current
    CamerasScreen(
        viewModel,
        CameraNavigation(
            back = { navigate("devices") },
            media = { navigate("media/$it") },
            chat = { navigate("chat/$it") },
            viewer = { grant, failed ->
                if (factory == null) {
                    androidx.compose.runtime.LaunchedEffect(Unit) { failed() }
                } else {
                    NativeCameraViewer(grant, factory, failed)
                }
            },
        ),
        deviceId,
    )
}
