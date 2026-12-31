package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.gaiaframework.gaia.core.model.CameraProfile

internal fun cameraNumberKeyboard() = KeyboardOptions(keyboardType = KeyboardType.Number)

@Composable
internal fun cameraProfileLabel(profile: CameraProfile): String {
    val width = profile.width
    val height = profile.height
    return if (width != null && height != null) {
        stringResource(
            R.string.camera_profile_dimensions,
            width,
            height,
            profile.framesPerSecond ?: 0,
        )
    } else {
        profile.codec.uppercase()
    }
}

@Composable
internal fun cameraStateLabel(state: String): String = stringResource(CAMERA_STATES[state] ?: R.string.camera_status_unknown)

private val CAMERA_STATES =
    mapOf(
        "requested" to R.string.camera_status_requested,
        "provisioning" to R.string.camera_status_provisioning,
        "starting" to R.string.camera_status_starting,
        "live" to R.string.camera_status_live,
        "reconnecting" to R.string.camera_status_reconnecting,
        "stopping" to R.string.camera_status_stopping,
        "stopped" to R.string.camera_status_stopped,
        "failed" to R.string.camera_status_failed,
        "expired" to R.string.camera_status_expired,
        "recording" to R.string.camera_status_recording,
        "finalizing" to R.string.camera_status_finalizing,
        "ready" to R.string.camera_status_ready,
        "canceled" to R.string.camera_status_canceled,
        "queued" to R.string.camera_status_queued,
        "sampling" to R.string.camera_status_sampling,
        "running" to R.string.camera_status_running,
        "completed" to R.string.camera_status_completed,
        "online" to R.string.camera_status_online,
        "offline" to R.string.camera_status_offline,
        "revoked" to R.string.camera_status_revoked,
    )
