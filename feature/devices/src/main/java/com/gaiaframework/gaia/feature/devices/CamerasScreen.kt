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
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.CameraSession
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
fun CamerasScreen(
    viewModel: CameraViewModel,
    navigation: CameraNavigation,
    initialDeviceId: String? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(initialDeviceId) { viewModel.onAction(CameraAction.Enter(initialDeviceId)) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onAction(CameraAction.Resume) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onAction(CameraAction.Pause) }
    DisposableEffect(viewModel) { onDispose { viewModel.onAction(CameraAction.Pause) } }
    CamerasContent(state, viewModel::onAction, navigation)
}

@Composable
fun CamerasContent(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    navigation: CameraNavigation,
) {
    val historyState = rememberSaveableStateHolder()
    BackHandler(state.selectedId != null) { if (state.busy == null) onAction(CameraAction.Back) }
    Column(Modifier.fillMaxSize()) {
        CameraHeader(state, onAction, navigation.back)
        if (state.loading || state.busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.selectedId == null) {
            historyState.SaveableStateProvider("history") { CameraSourceList(state, onAction) }
        } else {
            CameraSessionContent(state, onAction, navigation)
        }
    }
    CameraDialogs(state, onAction, navigation)
}

@Composable
private fun CameraHeader(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    back: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        GaiaIconButton(stringResource(R.string.camera_back), Icons.AutoMirrored.Outlined.ArrowBack, {
            if (state.selectedId == null) back() else onAction(CameraAction.Back)
        }, enabled = state.busy == null)
        Text(stringResource(R.string.camera_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        GaiaIconButton(
            stringResource(R.string.camera_refresh),
            Icons.Outlined.Refresh,
            { onAction(CameraAction.Refresh) },
            enabled = state.busy == null && !state.loading,
        )
    }
}

@Composable
private fun CameraSourceList(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
) {
    var historyDevice by rememberSaveable { mutableStateOf("") }
    var historySource by rememberSaveable { mutableStateOf("") }
    val byDevice = state.sessions.groupBy(CameraSession::deviceId)
    val filtered = if (historyDevice.isEmpty()) state.sessions else byDevice[historyDevice].orEmpty()
    val bySource = filtered.groupBy(CameraSession::sourceId)
    LazyColumn(
        Modifier.fillMaxSize().testTag("camera-sessions"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { CameraFeedback(state) }
        item { CameraStartContent(state, onAction) }
        item { Text(stringResource(R.string.camera_recent), style = MaterialTheme.typography.titleMedium) }
        item { Text(stringResource(R.string.camera_history_limit), style = MaterialTheme.typography.bodySmall) }
        if (!state.loading && state.sessions.isEmpty()) item { Text(stringResource(R.string.camera_no_sessions)) }
        item {
            CameraHistoryFilters(
                state,
                historyDevice,
                historySource,
                bySource.keys,
                onSelection = { device, source ->
                    historyDevice = device
                    historySource = source
                },
            )
        }
        val visible = if (historySource.isEmpty()) filtered else bySource[historySource].orEmpty()
        if (visible.isEmpty() && state.sessions.isNotEmpty()) item { Text(stringResource(R.string.camera_no_matching_history)) }
        items(visible, key = CameraSession::id) { session -> CameraSessionCard(session, state, onAction) }
    }
}

@Composable
private fun CameraHistoryFilters(
    state: CameraUiState,
    historyDevice: String,
    historySource: String,
    sources: Set<String>,
    onSelection: (String, String) -> Unit,
) {
    val devices = state.sessions.map(CameraSession::deviceId).toSet()
    if (devices.isEmpty() && historyDevice.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GaiaChoicePicker(
            stringResource(R.string.camera_history_device),
            historyDevice,
            listOf(GaiaChoice("", stringResource(R.string.camera_all_devices))) +
                (devices + listOfNotNull(historyDevice.takeIf(String::isNotEmpty))).map { id ->
                    GaiaChoice(
                        id,
                        state.devices.firstOrNull { it.id == id }?.name ?: id,
                    )
                },
        ) { onSelection(it, "") }
        if (historyDevice.isNotEmpty()) {
            GaiaChoicePicker(
                stringResource(R.string.camera_history_source),
                historySource,
                listOf(GaiaChoice("", stringResource(R.string.camera_all_sources))) +
                    (sources + listOfNotNull(historySource.takeIf(String::isNotEmpty))).map { id ->
                        GaiaChoice(
                            id,
                            state.devices
                                .firstOrNull { it.id == historyDevice }
                                ?.realtimeMediaSources
                                ?.firstOrNull { it.sourceId == id }
                                ?.label
                                ?: id,
                        )
                    },
            ) { onSelection(historyDevice, it) }
        }
    }
}

@Composable
private fun CameraSessionCard(
    session: CameraSession,
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
) {
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                state.devices.firstOrNull { it.id == session.deviceId }?.name ?: stringResource(R.string.camera_device),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.camera_session_profile, session.sourceId, session.profileId))
            Text(deviceTimestamp(session.createdAt), style = MaterialTheme.typography.bodySmall)
            Text(cameraStateLabel(session.state), style = MaterialTheme.typography.labelLarge)
            OutlinedButton({ onAction(CameraAction.Select(session.id)) }, enabled = state.busy == null) {
                Text(stringResource(R.string.camera_details))
            }
        }
    }
}

@Composable
private fun CameraStartContent(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
) {
    val enabled = state.busy == null && !state.loading
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.camera_start_title), style = MaterialTheme.typography.titleMedium)
            if (state.cameraDevices.isEmpty()) Text(stringResource(R.string.camera_no_sources))
            GaiaChoicePicker(
                stringResource(R.string.camera_device),
                state.form.deviceId,
                state.cameraDevices.map { GaiaChoice(it.id, it.name, cameraStateLabel(it.status)) },
                enabled,
            ) {
                onAction(CameraAction.Edit(state.form.copy(deviceId = it)))
            }
            CameraSourcePickers(state, enabled, onAction)
            OutlinedTextField(
                state.form.maximumSeconds,
                { onAction(CameraAction.Edit(state.form.copy(maximumSeconds = it))) },
                label = { Text(stringResource(R.string.camera_maximum)) },
                enabled = enabled,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = cameraNumberKeyboard(),
                isError = state.form.maximumSeconds.toIntOrNull() !in 30..86_400,
                supportingText = { Text(stringResource(R.string.camera_maximum_hint)) },
            )
            if (state.capabilities?.ready != true) Text(stringResource(R.string.camera_unavailable))
            Button({ onAction(CameraAction.Start) }, enabled = enabled && state.canStart) { Text(stringResource(R.string.camera_start)) }
        }
    }
}

@Composable
private fun CameraSourcePickers(
    state: CameraUiState,
    enabled: Boolean,
    onAction: (CameraAction) -> Unit,
) {
    GaiaChoicePicker(
        stringResource(R.string.camera_source),
        state.form.sourceId,
        state.device
            ?.realtimeMediaSources
            .orEmpty()
            .filter { "video" in it.kinds && "whip" in it.publisherModes }
            .map { GaiaChoice(it.sourceId, it.label ?: it.sourceId) },
        enabled,
    ) {
        onAction(CameraAction.Edit(state.form.copy(sourceId = it)))
    }
    GaiaChoicePicker(
        stringResource(R.string.camera_quality),
        state.form.profileId,
        state.profiles.map { GaiaChoice(it.id, it.id, cameraProfileLabel(it)) },
        enabled,
    ) {
        onAction(CameraAction.Edit(state.form.copy(profileId = it)))
    }
}

@Composable
internal fun CameraFeedback(state: CameraUiState) {
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    state.notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
}
