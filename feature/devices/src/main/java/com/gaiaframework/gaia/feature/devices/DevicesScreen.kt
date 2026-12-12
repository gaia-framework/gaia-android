package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
fun DevicesScreen(
    onAction: (String) -> Unit,
    viewModel: DevicesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DevicesContent(
        state,
        onOpenCameras = { onAction(state.selectedDevice?.id?.let { "cameras/$it" } ?: "cameras") },
        onAction = viewModel::onAction,
    )
}

@Composable
fun DevicesContent(
    state: DevicesUiState,
    onOpenCameras: (() -> Unit)? = null,
    onAction: (DevicesAction) -> Unit,
) {
    val holder = rememberSaveableStateHolder()
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val editor = state.ruleEditor
        when {
            editor != null ->
                Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                    DeviceRuleScreen(editor, state.actionKey == "rule-save", state.devices, onAction)
                }
            state.selectedDevice != null && maxWidth >= 840.dp ->
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(0.4f)) { holder.SaveableStateProvider("fleet") { DeviceFleet(state, null, onAction) } }
                    Box(Modifier.weight(0.6f)) {
                        holder.SaveableStateProvider(
                            "detail-${state.selectedDevice.id}",
                        ) { DeviceDetailScreen(state, onOpenCameras, onAction) }
                    }
                }
            state.selectedDevice != null ->
                holder.SaveableStateProvider("detail-${state.selectedDevice.id}") {
                    DeviceDetailScreen(state, onOpenCameras, onAction)
                }
            else -> holder.SaveableStateProvider("fleet") { DeviceFleet(state, onOpenCameras, onAction) }
        }
    }
    state.rotatedCredential?.let { RotatedCredentialDialog(it.deviceKey, onAction) }
}

@Composable
private fun DeviceFleet(
    state: DevicesUiState,
    onOpenCameras: (() -> Unit)?,
    onAction: (DevicesAction) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        DeviceFleetHeader(state, onOpenCameras, onAction)
        DeviceFleetTabs(state.tab, onAction)
        state.error?.let { DeviceError(it, onAction) }
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> DeviceTabContent(state, onAction)
        }
    }
}

@Composable
private fun DeviceFleetHeader(
    state: DevicesUiState,
    onOpenCameras: (() -> Unit)?,
    onAction: (DevicesAction) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            GaiaHeading(stringResource(R.string.gaia_devices_connected_devices))
            Text(
                stringResource(
                    R.string.gaia_devices_value_online_value_total,
                    state.devices.count { isDeviceOnline(it.status) },
                    state.devices.size,
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        DeviceCamerasButton(onOpenCameras, state.actionKey == null)
        GaiaIconButton(
            stringResource(R.string.gaia_devices_refresh_devices),
            Icons.Outlined.Refresh,
            { onAction(DevicesAction.Refresh) },
            enabled =
                state.actionKey == null,
        )
    }
}

@Composable
internal fun DeviceCamerasButton(
    onOpenCameras: (() -> Unit)?,
    enabled: Boolean,
) {
    if (onOpenCameras != null) {
        GaiaIconButton(stringResource(R.string.camera_title), Icons.Outlined.Videocam, onOpenCameras, enabled = enabled)
    }
}

@Composable
private fun DeviceFleetTabs(
    selected: DeviceFleetTab,
    onAction: (DevicesAction) -> Unit,
) {
    PrimaryScrollableTabRow(selectedTabIndex = DeviceFleetTab.entries.indexOf(selected), edgePadding = 12.dp) {
        DeviceFleetTab.entries.forEach { tab ->
            Tab(
                selected = selected == tab,
                onClick = { onAction(DevicesAction.SelectTab(tab)) },
                text = { Text(tab.title) },
            )
        }
    }
}

@Composable
private fun DeviceError(
    message: String,
    onAction: (DevicesAction) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
        TextButton(onClick = { onAction(DevicesAction.ClearError) }) { Text(stringResource(R.string.gaia_devices_dismiss)) }
    }
}

@Composable
private fun DeviceTabContent(
    state: DevicesUiState,
    onAction: (DevicesAction) -> Unit,
) {
    when (state.tab) {
        DeviceFleetTab.Overview -> DeviceOverview(state, onAction)
        DeviceFleetTab.Devices -> DeviceList(state, onAction)
        DeviceFleetTab.Events -> DeviceEvents(state, onAction)
        DeviceFleetTab.Commands -> DeviceCommands(state, onAction)
        DeviceFleetTab.Rules -> DeviceRules(state, onAction)
        DeviceFleetTab.Enrollments -> DeviceEnrollments(state, onAction)
    }
}

@Composable
internal fun statusColor(status: String): Color =
    if (isDeviceOnline(status) || status == "healthy") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
