package com.gaiaframework.gaia.feature.devices

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.ui.GaiaIconButton

private const val NOT_REPORTED = "Not reported"

private enum class DeviceDetailTab(
    val title: String,
) {
    Overview("Overview"),
    Capabilities("Capabilities"),
    Connections("Connections"),
    Activity("Activity"),
}

@Composable
internal fun DeviceDetailScreen(
    state: DevicesUiState,
    onOpenCameras: (() -> Unit)?,
    onAction: (DevicesAction) -> Unit,
) {
    val device = state.selectedDevice ?: return
    var tab by rememberSaveable(device.id) { mutableStateOf(DeviceDetailTab.Overview) }
    var pendingMutation by remember(device.id) { mutableStateOf<DevicesAction.DeviceMutation?>(null) }
    BackHandler { onAction(DevicesAction.CloseDevice) }

    Column(Modifier.fillMaxSize()) {
        DeviceDetailHeader(state, device, onOpenCameras, onAction)
        DeviceDetailTabs(tab) { tab = it }
        DeviceDetailStatus(state)
        when (tab) {
            DeviceDetailTab.Overview -> DeviceSummary(state, device, onAction) { pendingMutation = it }
            DeviceDetailTab.Capabilities -> DeviceCapabilities(device)
            DeviceDetailTab.Connections -> DeviceConnections(state)
            DeviceDetailTab.Activity -> DeviceActivity(state)
        }
    }
    pendingMutation?.let { mutation ->
        val (title, message) = mutationConfirmation(mutation)
        ConfirmationDialog(title, message, onConfirm = {
            pendingMutation = null
            onAction(mutation)
        }, onDismiss = { pendingMutation = null })
    }
}

@Composable
private fun DeviceDetailHeader(
    state: DevicesUiState,
    device: ConnectedDevice,
    onOpenCameras: (() -> Unit)?,
    onAction: (DevicesAction) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        GaiaIconButton(stringResource(R.string.gaia_devices_back_to_devices), Icons.AutoMirrored.Outlined.ArrowBack, {
            onAction(DevicesAction.CloseDevice)
        })
        Text(
            device.name,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        DeviceCamerasButton(onOpenCameras, state.actionKey == null)
        GaiaIconButton(
            stringResource(R.string.gaia_devices_refresh_device_details),
            Icons.Outlined.Refresh,
            { onAction(DevicesAction.OpenDevice(device)) },
            enabled = !state.detailLoading && state.actionKey == null,
        )
    }
}

@Composable
private fun DeviceDetailTabs(
    tab: DeviceDetailTab,
    onTab: (DeviceDetailTab) -> Unit,
) {
    PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 8.dp) {
        DeviceDetailTab.entries.forEach { item ->
            Tab(selected = item == tab, onClick = { onTab(item) }, text = { Text(item.title) })
        }
    }
}

@Composable
private fun DeviceDetailStatus(state: DevicesUiState) {
    if (state.detailLoading || state.actionKey != null) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
    state.detailError?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun DeviceSummary(
    state: DevicesUiState,
    device: ConnectedDevice,
    onAction: (DevicesAction) -> Unit,
    onConfirm: (DevicesAction.DeviceMutation) -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            DeviceSection("Status") {
                DeviceValue("Connection", device.status)
                DeviceValue("Health", device.health ?: "Unknown")
                DeviceValue("Trust", if (device.trusted) "Trusted" else "Not trusted")
                DeviceValue("Last seen", deviceTimestamp(device.lastSeenAt))
                DeviceValue("Active connections", device.activeConnectionCount.toString())
                DeviceValue("Reconnects", device.reconnectCount.toString())
                device.lastIssue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        item {
            DeviceRuntime(device)
        }
        item {
            DeviceSection("Automation") {
                Text(stringResource(R.string.gaia_devices_activity_description))
                OutlinedButton(onClick = {
                    onAction(DevicesAction.ViewDeviceEvents(device.id))
                }) { Text(stringResource(R.string.gaia_devices_view_device_events)) }
                OutlinedButton(onClick = {
                    onAction(DevicesAction.OpenRule(deviceId = device.id))
                }) { Text(stringResource(R.string.gaia_devices_create_rule_for_this_device)) }
            }
        }
        item {
            DeviceSection("Manage device") {
                Text(
                    stringResource(R.string.gaia_devices_connection_actions_description),
                    style = MaterialTheme.typography.bodyMedium,
                )
                val enabled = state.actionKey == null && !state.detailLoading
                DeviceManagementAction("Disconnect", enabled) { onConfirm(DevicesAction.Disconnect(device.id)) }
                DeviceManagementAction("Rotate credential", enabled) { onConfirm(DevicesAction.RotateCredential(device.id)) }
                DeviceManagementAction("Revoke access", enabled) { onConfirm(DevicesAction.Revoke(device.id)) }
                DeviceManagementAction("Delete device", enabled) { onConfirm(DevicesAction.Delete(device.id)) }
            }
        }
    }
}

@Composable
private fun DeviceManagementAction(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(label) }
}

@Composable
private fun DeviceCapabilities(device: ConnectedDevice) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                stringResource(R.string.gaia_devices_actions_value, device.capabilities.size),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (device.capabilities.isEmpty()) item { Text(stringResource(R.string.gaia_devices_no_actions_reported)) }
        items(device.capabilities) { Text(it, style = MaterialTheme.typography.bodyMedium) }
        item {
            Text(
                stringResource(R.string.gaia_devices_supported_event_types_value, device.supportedEvents.size),
                Modifier.padding(top = 16.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (device.supportedEvents.isEmpty()) item { Text(stringResource(R.string.gaia_devices_no_event_types_reported)) }
        items(device.supportedEvents) { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun DeviceConnections(state: DevicesUiState) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.connections.isEmpty() && !state.detailLoading) item { Text(stringResource(R.string.gaia_devices_no_connection_history)) }
        items(state.connections, key = { it.id }) { connection ->
            DeviceSection(connection.label ?: connection.runtimeKind ?: "Connection") {
                DeviceValue("Status", connection.status)
                DeviceValue("Connected", deviceTimestamp(connection.connectedAt))
                DeviceValue("Last heartbeat", deviceTimestamp(connection.lastHeartbeatAt))
                connection.workingDirectory?.let { DeviceValue("Working directory", it) }
                if (connection.allowedRoots.isNotEmpty()) DeviceValue("Allowed roots", connection.allowedRoots.joinToString("\n"))
            }
        }
    }
}

@Composable
private fun DeviceActivity(state: DevicesUiState) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text(stringResource(R.string.gaia_devices_action_audit), style = MaterialTheme.typography.titleMedium) }
        if (state.audit.isEmpty() && !state.detailLoading) item { Text(stringResource(R.string.gaia_devices_no_audited_actions)) }
        items(state.audit, key = { it.id }) { audit ->
            ExpandableDeviceEntry(audit.action, "${audit.status} · ${deviceTimestamp(audit.requestedAt)}") {
                audit.permissionCategory?.let { DeviceValue("Permission", it) }
                audit.target?.let { DeviceValue("Target", it) }
                audit.completedAt?.let { DeviceValue("Completed", deviceTimestamp(it)) }
                audit.errorMessage?.let { DeviceValue("Error", it) }
            }
        }
    }
}

private fun mutationConfirmation(action: DevicesAction.DeviceMutation): Pair<String, String> =
    when (action) {
        is DevicesAction.RotateCredential -> "Rotate credential?" to "The existing device credential will stop working."
        is DevicesAction.Revoke -> "Revoke device?" to "The device will lose access until it is enrolled again."
        is DevicesAction.Delete -> "Delete device?" to "The device and its server-side record will be removed."
        is DevicesAction.Disconnect -> "Disconnect device?" to "The active device connection will end."
        is DevicesAction.RevokeEnrollment -> "Revoke enrollment?" to "The enrollment will no longer be valid."
    }

@Composable
private fun DeviceRuntime(device: ConnectedDevice) {
    DeviceSection("Runtime") {
        DeviceValue("Platform", device.platform ?: NOT_REPORTED)
        DeviceValue("Runtime", device.runtimeKind ?: NOT_REPORTED)
        DeviceValue("Transport", device.transport ?: NOT_REPORTED)
        device.clientVersion?.let { DeviceValue("Client version", it) }
        device.workingDirectory?.let { DeviceValue("Working directory", it) }
        DeviceValue("Device ID", device.id)
    }
}
