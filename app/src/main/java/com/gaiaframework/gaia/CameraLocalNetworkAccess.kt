package com.gaiaframework.gaia

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun CameraLocalNetworkAccess(
    endpoint: String,
    content: @Composable () -> Unit,
) {
    if (Build.VERSION.SDK_INT < 37) {
        content()
        return
    }
    val access = rememberCameraPermission()
    val local by produceState<Boolean?>(null, endpoint) {
        value = withContext(Dispatchers.IO) { cameraUsesLocalNetwork(endpoint) }
    }
    when {
        access.granted || local == false -> content()
        local == null -> CircularProgressIndicator()
        else -> CameraLocalNetworkPermission(access.settings, access.request)
    }
}

private data class CameraPermissionState(
    val granted: Boolean,
    val settings: Boolean,
    val request: () -> Unit,
)

@Composable
private fun rememberCameraPermission(): CameraPermissionState {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val permission = Manifest.permission.ACCESS_LOCAL_NETWORK

    fun allowed() = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            granted = it
            settings = !it && activity?.let { owner -> !ActivityCompat.shouldShowRequestPermissionRationale(owner, permission) } == true
        }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = allowed() }
    return CameraPermissionState(granted, settings) {
        if (settings) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        } else {
            launcher.launch(permission)
        }
    }
}

@Composable
internal fun CameraLocalNetworkPermission(
    settings: Boolean,
    request: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.camera_local_network_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.camera_local_network_description))
        if (settings) Text(stringResource(R.string.camera_local_network_denied))
        Button(request) {
            Text(stringResource(if (settings) R.string.camera_local_network_settings else R.string.camera_local_network_allow))
        }
    }
}
