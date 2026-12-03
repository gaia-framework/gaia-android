package com.gaiaframework.gaia

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.gaiaframework.gaia.core.model.CameraViewerGrant
import com.gaiaframework.gaia.core.realtime.camera.CameraViewerCallbacks
import com.gaiaframework.gaia.core.realtime.camera.CameraViewerFactory
import kotlinx.coroutines.CancellationException

@Composable
internal fun NativeCameraViewer(
    grant: CameraViewerGrant,
    factory: CameraViewerFactory,
    failed: () -> Unit,
) {
    CameraLocalNetworkAccess(grant.websocketUrl) {
        ConnectedCameraViewer(grant, factory, failed)
    }
}

@Composable
private fun ConnectedCameraViewer(
    grant: CameraViewerGrant,
    factory: CameraViewerFactory,
    failed: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ready by remember(grant) { mutableStateOf(false) }
    var muted by remember(grant) { mutableStateOf(true) }
    var unavailable by remember(grant) { mutableStateOf(false) }
    val viewer =
        remember(grant, factory) {
            factory.create(context, scope, CameraViewerCallbacks({ ready = it }, failed, { muted = it }))
        }
    DisposableEffect(viewer) { onDispose { viewer.close() } }
    LaunchedEffect(viewer) {
        try {
            viewer.connect(grant)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            viewer.close()
            failed()
        }
    }
    LaunchedEffect(viewer, ready) {
        if (!ready) {
            kotlinx.coroutines.delay(30_000)
            if (!ready) {
                viewer.close()
                failed()
            }
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(factory = { viewer.view }, modifier = Modifier.fillMaxSize())
            if (!ready) CircularProgressIndicator()
        }
        TextButton({
            unavailable = !viewer.setMuted(!muted)
        }, Modifier.align(Alignment.CenterHorizontally)) {
            Text(stringResource(if (muted) R.string.camera_viewer_unmute else R.string.camera_viewer_mute))
        }
        if (unavailable) Text(stringResource(R.string.camera_viewer_voice_active), Modifier.padding(horizontal = 16.dp))
    }
}
