package com.gaiaframework.gaia.feature.code.connection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.PairedDevice
import com.gaiaframework.gaia.feature.code.CodeViewModel
import com.gaiaframework.gaia.feature.code.DeviceAction
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun DeviceDialog(
    model: CodeViewModel,
    close: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var duration by remember { mutableStateOf<Int?>(null) }
    var account by remember { mutableStateOf<String?>(null) }
    var devices by remember { mutableStateOf<List<PairedDevice>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun perform(action: DeviceAction) {
        if (loading) return
        loading = true
        message = null
        scope.launch {
            val result = runCatching { model.devices.perform(action) }
            ensureActive()
            devices = result.getOrNull()
            message = deviceStatus(action, result.exceptionOrNull())
            loading = false
        }
    }
    LaunchedEffect(model) {
        perform(DeviceAction.Load)
        account = runCatching { model.devices.account() }.getOrNull()
        ensureActive()
        duration = runCatching { model.devices.duration() }.getOrNull()
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = close,
        title = { Text("Paired devices") },
        confirmButton = { TextButton(onClick = close) { Text("Done") } },
        dismissButton = { TextButton(onClick = { perform(DeviceAction.Load) }, enabled = !loading) { Text("Refresh") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DeviceHeader(model.devices.server, account, duration)
                message?.let { Text(it) }
                if (loading) CircularProgressIndicator()
                if (devices?.isEmpty() == true) Text("No paired devices.")
                devices.orEmpty().sortedBy { it.state != "pending" }.forEach { device ->
                    key(device) {
                        HorizontalDivider()
                        DeviceRow(device, !loading, ::perform)
                    }
                }
            }
        },
    )
}

@Composable
private fun DeviceHeader(
    server: String?,
    account: String?,
    duration: Int?,
) {
    server?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
    account?.let { Text(it) }
    Text("These devices can access your Code sessions. Local Agent computers and GitHub permissions are managed separately.")
    duration?.let { Text("New approvals expire after $it days of inactivity unless you choose otherwise.") }
}

private fun deviceStatus(
    action: DeviceAction,
    error: Throwable?,
): String? {
    if (error != null) {
        return when ((error as? CodeFailure)?.status) {
            401, 403 -> "Sign in to GAIA again to verify this request, then refresh the device list."
            404, 409 -> "This request may have expired. Refresh to check the current list."
            else -> "Couldn’t confirm the change. Refresh to check before trying again."
        }
    }
    return when (action) {
        DeviceAction.Load -> null
        is DeviceAction.Approve -> "Verified. Return to GAIA Code to reconnect."
        is DeviceAction.Remove -> "Device removed. Server tasks continue."
    }
}

private val platformNames =
    mapOf(
        "web" to "Web browser",
        "windows" to "Windows",
        "ios" to "iPhone",
        "ipados" to "iPad",
        "macos" to "Mac",
        "android" to "Android",
    )

internal fun deviceName(
    label: String?,
    platform: String?,
): String {
    val display = platformNames[platform] ?: platform?.takeIf { it.isNotBlank() }
    val name = label?.takeIf { it.isNotBlank() } ?: display ?: "Temporary pairing"
    return if (display == null || name.contains(display, ignoreCase = true)) name else "$name · $display"
}

@Composable
private fun DeviceRow(
    device: PairedDevice,
    enabled: Boolean,
    perform: (DeviceAction) -> Unit,
) {
    var removing by remember { mutableStateOf(false) }
    val name = deviceName(device.label, device.platform)
    Text(name, style = MaterialTheme.typography.titleMedium)
    when (device.state) {
        "pending" -> ApproveDevice(device, enabled && !removing, perform)
        "trusted" -> {
            Text(if (device.untilRemoved) "Trusted until removed" else "Trusted until ${localTime(device.expiresAt)}")
            device.lastUsedAt?.let { Text("Last used ${localTime(it)}") }
            TextButton(onClick = { perform(DeviceAction.Approve(device, false)) }, enabled = enabled && !removing) {
                Text("Verify again")
            }
        }
        else -> Text("Expires ${localTime(device.expiresAt)}")
    }
    if (removing) {
        Text("Remove this device’s Code access? Running tasks continue.")
        Row {
            TextButton(onClick = { removing = false }) { Text("Cancel") }
            Button(onClick = { perform(DeviceAction.Remove(device)) }, enabled = enabled) { Text("Remove device") }
        }
    } else {
        TextButton(onClick = { removing = true }, enabled = enabled) { Text("Remove") }
    }
}

@Composable
private fun ApproveDevice(
    device: PairedDevice,
    enabled: Boolean,
    perform: (DeviceAction) -> Unit,
) {
    var permanent by remember { mutableStateOf(false) }
    Text("Match this number on your device before approving. Request expires ${localTime(device.expiresAt)}.")
    Text(device.verificationCode.orEmpty(), style = MaterialTheme.typography.headlineSmall)
    if (device.canStayUntilRemoved) {
        Row(
            Modifier.toggleable(permanent, enabled, Role.Checkbox) { permanent = it },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(permanent, null, enabled = enabled)
            Text("Stay signed in until removed")
        }
    }
    Button(onClick = { perform(DeviceAction.Approve(device, permanent)) }, enabled = enabled) { Text("Codes match · Approve") }
}

private fun localTime(value: String): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(Instant.parse(value))
