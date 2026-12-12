package com.gaiaframework.gaia.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.ui.LocalNavigationGuard

@Composable
internal fun SettingsSaveBar(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.saveError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(
                        if (state.hasUnsavedChanges) R.string.gaia_settings_unsaved_changes else R.string.gaia_settings_up_to_date,
                    ),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.hasUnsavedChanges) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = {
                    onAction(SettingsAction.Save)
                }, enabled = state.canSave, modifier = Modifier.testTag("settings-save")) {
                    Text(stringResource(if (state.isSaving) R.string.gaia_settings_saving else R.string.gaia_settings_save_settings))
                }
            }
        }
    }
}

@Composable
internal fun SettingsLeaveGuard(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val guard = LocalNavigationGuard.current
    BackHandler(enabled = guard != null && (state.hasUnsavedChanges || state.isSaving)) { guard?.back() }
    RegisterSettingsNavigation(state, onAction)
    LaunchedEffect(guard, state.navigationReady, state.pendingNavigation) {
        if (guard != null && state.navigationReady) {
            val request = checkNotNull(state.pendingNavigation)
            onAction(SettingsAction.CancelLeaving)
            guard.proceed(request)
        }
    }
    state.pendingNavigation?.let { request ->
        SettingsLeaveDialog(
            state,
            onCancel = { onAction(SettingsAction.CancelLeaving) },
            onSave = { onAction(SettingsAction.SaveAndLeave) },
            onDiscard = {
                onAction(SettingsAction.Discard)
                guard?.proceed(request)
            },
        )
    }
}

@Composable
private fun RegisterSettingsNavigation(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val guard = LocalNavigationGuard.current
    val current by rememberUpdatedState(state)
    val action by rememberUpdatedState(onAction)
    DisposableEffect(guard) {
        val unregister =
            guard?.register { request ->
                if (current.hasUnsavedChanges ||
                    current.isSaving
                ) {
                    action(SettingsAction.LeaveRequested(request))
                } else {
                    guard.proceed(request)
                }
            }
        onDispose { unregister?.invoke() }
    }
}

@Composable
private fun SettingsLeaveDialog(
    state: SettingsUiState,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(Icons.Outlined.Save, contentDescription = null) },
        title = { Text(stringResource(R.string.gaia_settings_save_changes_question)) },
        text = { Text(state.saveError ?: stringResource(R.string.gaia_settings_leave_hint)) },
        confirmButton = {
            TextButton(onClick = onSave, enabled = !state.isSaving) {
                Text(stringResource(if (state.isSaving) R.string.gaia_settings_saving else R.string.gaia_settings_save))
            }
        },
        dismissButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.gaia_settings_cancel)) }
                TextButton(
                    onClick = onDiscard,
                    enabled = !state.isSaving,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.gaia_settings_discard)) }
            }
        },
    )
}
