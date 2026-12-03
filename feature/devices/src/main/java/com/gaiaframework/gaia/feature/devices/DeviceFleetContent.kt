package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.DeviceCommand
import com.gaiaframework.gaia.core.model.DeviceEnrollment
import com.gaiaframework.gaia.core.model.DeviceEvent
import com.gaiaframework.gaia.core.model.DeviceEventRule
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
internal fun DeviceOverview(
    state: DevicesUiState,
    onAction: (DevicesAction) -> Unit,
) {
    val activeRules = state.rules.count(DeviceEventRule::enabled)
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(16.dp),
    ) {
        item {
            SummaryCard(
                "Connections",
                "${state.devices.count { isDeviceOnline(it.status) }} online · " +
                    "Active connections: ${state.devices.sumOf(ConnectedDevice::activeConnectionCount)}",
            )
        }
        item { SummaryCard("Automation", "$activeRules active rules · ${state.events.size} recent events") }
        item { SummaryCard("Enrollments", "${state.enrollments.count { it.status == "pending" }} pending enrollments") }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    onClick = { onAction(DevicesAction.SelectTab(DeviceFleetTab.Devices)) },
                ) { Text(stringResource(R.string.gaia_devices_view_fleet)) }
                OutlinedButton(onClick = { onAction(DevicesAction.OpenRule()) }) { Text(stringResource(R.string.gaia_devices_create_rule)) }
            }
        }
        items(state.devices.take(5), key = ConnectedDevice::id) { DeviceCard(it, onAction) }
    }
}

@Composable
private fun SummaryCard(
    title: String,
    summary: String,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(summary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun DeviceList(
    state: DevicesUiState,
    onAction: (DevicesAction) -> Unit,
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(12.dp),
    ) {
        if (state.devices.isEmpty()) item { EmptyFleetMessage("No connected devices") }
        items(state.devices, key = ConnectedDevice::id) { DeviceCard(it, onAction) }
    }
}

@Composable
private fun DeviceCard(
    device: ConnectedDevice,
    onAction: (DevicesAction) -> Unit,
) {
    GaiaCard(onClick = { onAction(DevicesAction.OpenDevice(device)) }, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(device.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
            }
            Text(device.status, color = statusColor(device.status))
            Text(listOfNotNull(device.platform, device.runtimeKind?.replace('_', ' ')).joinToString(" · "))
            Text(
                stringResource(R.string.gaia_devices_actions_value_events_value, device.capabilities.size, device.supportedEvents.size) +
                    "Connections: ${device.activeConnectionCount}",
                style = MaterialTheme.typography.bodySmall,
            )
            device.lastIssue?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
internal fun DeviceEvents(
    state: DevicesUiState,
    onAction: (DevicesAction) -> Unit,
) {
    PagedFleetList(
        state = state,
        filters = { DeviceEventFilters(state, onAction) },
        emptyMessage = "No device events match these filters",
        onAction = onAction,
    ) {
        items(state.events, key = DeviceEvent::id) { event ->
            ExpandableDeviceEntry(event.eventType, listOfNotNull(event.severity, deviceTimestamp(event.occurredAt)).joinToString(" · ")) {
                DeviceValue("Device", state.devices.firstOrNull { it.id == event.deviceId }?.name ?: event.deviceId)
                DeviceValue("Received", deviceTimestamp(event.receivedAt))
                if (event.payloadSummary.isNotBlank()) DeviceValue("Event details", event.payloadSummary)
            }
        }
    }
}

@Composable
private fun DeviceEventFilters(
    state: DevicesUiState,
    onAction: (DevicesAction) -> Unit,
) {
    FilterFields(
        spec =
            FilterSpec(
                values = listOf(state.filters.deviceId, state.filters.eventType, state.filters.severity),
                labels = listOf("Device ID", "Event type", "Severity"),
            ),
        onChanged = { values ->
            onAction(
                DevicesAction.UpdateFilters(
                    state.filters.copy(deviceId = values[0], eventType = values[1], severity = values[2]),
                ),
            )
        },
        onApply = { onAction(DevicesAction.SelectTab(DeviceFleetTab.Events)) },
    )
}

@Composable
internal fun DeviceCommands(
    state: DevicesUiState,
    onAction: (DevicesAction) -> Unit,
) {
    PagedFleetList(
        state = state,
        filters = { DeviceCommandFilters(state, onAction) },
        emptyMessage = "No commands match these filters",
        onAction = onAction,
    ) {
        items(state.commands, key = DeviceCommand::id) { command ->
            ExpandableDeviceEntry(command.label, "${command.action} · ${command.status}") {
                DeviceValue("Device", state.devices.firstOrNull { it.id == command.deviceId }?.name ?: command.deviceId)
                DeviceValue("Attempts", command.attemptCount.toString())
                DeviceValue("Created", deviceTimestamp(command.createdAt))
                command.completedAt?.let { DeviceValue("Completed", deviceTimestamp(it)) }
                command.runtimeKind?.let { DeviceValue("Runtime", it) }
                command.errorSummary?.let { DeviceValue("Error", it) }
            }
        }
    }
}

@Composable
private fun DeviceCommandFilters(
    state: DevicesUiState,
    onAction: (DevicesAction) -> Unit,
) {
    FilterFields(
        spec =
            FilterSpec(
                values = listOf(state.filters.deviceId, state.filters.commandAction, state.filters.commandStatus),
                labels = listOf("Device ID", "Action", "Status"),
            ),
        onChanged = { values ->
            onAction(
                DevicesAction.UpdateFilters(
                    state.filters.copy(deviceId = values[0], commandAction = values[1], commandStatus = values[2]),
                ),
            )
        },
        onApply = { onAction(DevicesAction.SelectTab(DeviceFleetTab.Commands)) },
    )
}

@Composable
internal fun DeviceRules(
    state: DevicesUiState,
    onAction: (DevicesAction) -> Unit,
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(12.dp)) {
        item { Button(onClick = { onAction(DevicesAction.OpenRule()) }) { Text(stringResource(R.string.gaia_devices_create_event_rule)) } }
        if (state.rules.isEmpty()) item { EmptyFleetMessage("No event rules") }
        items(state.rules, key = DeviceEventRule::id) { rule -> RuleCard(rule, state.actionKey, onAction) }
        if (state.hasMore) item { LoadMoreButton(state.loadingMore, onAction) }
    }
}

@Composable
private fun RuleCard(
    rule: DeviceEventRule,
    actionKey: String?,
    onAction: (DevicesAction) -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(rule.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(
                    modifier = Modifier.semantics { contentDescription = "Enable ${rule.name}" },
                    checked = rule.enabled,
                    onCheckedChange = { onAction(DevicesAction.ToggleRule(rule)) },
                    enabled = actionKey == null,
                )
            }
            Text(
                if (rule.effects.size == 1) {
                    "${rule.eventType} → ${rule.actionType.replace('_', ' ')}"
                } else {
                    "${rule.eventType} → ${rule.effects.size} ordered effects"
                },
            )
            Text(
                stringResource(
                    R.string.gaia_devices_cooldown_values_value_hour_value_attempts,
                    rule.cooldownSeconds,
                    rule.hourlyAttemptLimit,
                    rule.attemptCount,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GaiaIconButton(
                    stringResource(R.string.gaia_devices_edit_event_rule),
                    Icons.Outlined.Edit,
                    { onAction(DevicesAction.OpenRule(rule)) },
                    enabled = actionKey == null,
                )
                GaiaIconButton(
                    stringResource(R.string.gaia_devices_delete_event_rule),
                    Icons.Outlined.Delete,
                    { confirmDelete = true },
                    enabled =
                        actionKey == null,
                )
            }
        }
    }
    if (confirmDelete) {
        ConfirmationDialog(
            title = "Delete event rule?",
            message = "${rule.name} will stop processing device events.",
            onConfirm = {
                confirmDelete = false
                onAction(DevicesAction.DeleteRule(rule.id))
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
internal fun DeviceEnrollments(
    state: DevicesUiState,
    onAction: (DevicesAction) -> Unit,
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(12.dp)) {
        item {
            FilterFields(
                spec = FilterSpec(values = listOf(state.filters.enrollmentStatus), labels = listOf("Status")),
                onChanged = { values ->
                    onAction(DevicesAction.UpdateFilters(state.filters.copy(enrollmentStatus = values.first())))
                },
                onApply = { onAction(DevicesAction.SelectTab(DeviceFleetTab.Enrollments)) },
            )
        }
        if (state.enrollments.isEmpty()) item { EmptyFleetMessage("No enrollments") }
        items(state.enrollments, key = DeviceEnrollment::id) { enrollment ->
            EnrollmentCard(enrollment, state.actionKey, onAction)
        }
        if (state.hasMore) item { LoadMoreButton(state.loadingMore, onAction) }
    }
}

@Composable
private fun EnrollmentCard(
    enrollment: DeviceEnrollment,
    actionKey: String?,
    onAction: (DevicesAction) -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    ExpandableDeviceEntry(enrollment.label, enrollment.status.replace('_', ' ')) {
        enrollment.runtimeKind?.let { DeviceValue("Runtime", it.replace('_', ' ')) }
        DeviceValue("Expires", deviceTimestamp(enrollment.expiresAt))
        if (enrollment.status != "revoked") {
            TextButton(onClick = { confirm = true }, enabled = actionKey == null) {
                Text(stringResource(R.string.gaia_devices_revoke_enrollment), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (confirm) {
        ConfirmationDialog(
            title = "Revoke enrollment?",
            message = "This enrollment can no longer be used to connect a device.",
            onConfirm = {
                confirm = false
                onAction(DevicesAction.RevokeEnrollment(enrollment.id))
            },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun PagedFleetList(
    state: DevicesUiState,
    filters: @Composable () -> Unit,
    emptyMessage: String,
    onAction: (DevicesAction) -> Unit,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(12.dp)) {
        item { filters() }
        val empty =
            when (state.tab) {
                DeviceFleetTab.Events -> state.events.isEmpty()
                DeviceFleetTab.Commands -> state.commands.isEmpty()
                else -> false
            }
        if (empty) item { EmptyFleetMessage(emptyMessage) }
        content()
        if (state.hasMore) item { LoadMoreButton(state.loadingMore, onAction) }
    }
}

@Composable
private fun LoadMoreButton(
    loading: Boolean,
    onAction: (DevicesAction) -> Unit,
) {
    OutlinedButton(onClick = { onAction(DevicesAction.LoadMore) }, enabled = !loading) {
        Text(if (loading) stringResource(R.string.gaia_devices_loading) else stringResource(R.string.gaia_devices_load_more))
    }
}

@Composable
private fun EmptyFleetMessage(message: String) {
    Text(message, modifier = Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge)
}

@Composable
internal fun ConfirmationDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.gaia_devices_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_devices_cancel)) } },
    )
}
