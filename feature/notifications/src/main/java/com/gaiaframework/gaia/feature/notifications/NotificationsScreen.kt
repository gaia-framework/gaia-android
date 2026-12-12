package com.gaiaframework.gaia.feature.notifications

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.model.NotificationPreferences
import com.gaiaframework.gaia.core.ui.GaiaDialogContent

@Composable
fun NotificationsScreen(
    onAction: (String) -> Unit,
    viewModel: NotificationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    NotificationsContent(state, viewModel::onAction, onAction)
}

@Composable
fun NotificationsContent(
    state: NotificationsUiState,
    onAction: (NotificationsAction) -> Unit,
    onOpen: (String) -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val savePreferences = rememberSavePreferencesAction(state.preferences, onAction)
    val snackbar = remember { SnackbarHostState() }
    val feedback = state.feedback
    val feedbackText = feedback?.let { stringResource(it.result.messageResource()) }
    LaunchedEffect(feedback?.id) {
        if (feedback != null && feedbackText != null) {
            snackbar.showSnackbar(feedbackText)
            onAction(NotificationsAction.FeedbackShown(feedback.id))
        }
    }
    BackHandler(enabled = state.selecting && !state.busy) { onAction(NotificationsAction.ClearSelection) }
    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = state.loading,
            onRefresh = { onAction(NotificationsAction.Refresh) },
        ) {
            NotificationsList(state, onAction, onOpen, onDelete = { confirmDelete = true })
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }
    if (state.preferencesOpen) {
        NotificationPreferencesDialog(state.preferences, state.busy || state.loading, onAction, savePreferences)
    }
    if (confirmDelete) {
        DeleteNotificationsDialog(state.busy || state.loading, onConfirm = {
            onAction(NotificationsAction.DeleteSelected)
            confirmDelete = false
        }, onDismiss = { confirmDelete = false })
    }
}

@Composable
private fun NotificationsList(
    state: NotificationsUiState,
    onAction: (NotificationsAction) -> Unit,
    onOpen: (String) -> Unit,
    onDelete: () -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { NotificationsHeader(state, onAction, onDelete) }
        if (!state.loading && state.error == null && state.items.isEmpty()) {
            item { EmptyNotifications(state.archived) }
        }
        items(state.items, key = NotificationItem::id) { notification ->
            NotificationRow(
                notification = notification,
                state = NotificationRowState(notification.id in state.selectedIds, state.selecting, !state.busy && !state.loading),
                onSelected = { onAction(NotificationsAction.ToggleSelected(notification.id)) },
                onOpen = {
                    if (!notification.read) onAction(NotificationsAction.SetRead(notification.id, true))
                    notification.href?.let(onOpen)
                },
                onRead = { onAction(NotificationsAction.SetRead(notification.id, !notification.read)) },
            )
        }
    }
}

@Composable
private fun DeleteNotificationsDialog(
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gaia_notifications_delete_selected_notifications)) },
        text = { Text(stringResource(R.string.gaia_notifications_delete_description)) },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !busy) {
                Text(stringResource(R.string.gaia_notifications_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_notifications_cancel)) }
        },
    )
}

@Composable
private fun EmptyNotifications(archived: Boolean) {
    val emptyMessage =
        if (archived) {
            R.string.gaia_notifications_no_archived_notifications
        } else {
            R.string.gaia_notifications_no_notifications
        }
    Text(stringResource(emptyMessage), modifier = Modifier.padding(20.dp))
}

@Composable
private fun rememberSavePreferencesAction(
    preferences: NotificationPreferences?,
    onAction: (NotificationsAction) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            onAction(NotificationsAction.SavePreferences)
        }
    return {
        val pushSelected = preferences?.categories?.values?.any { it.push } == true
        val permissionMissing =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (pushSelected && permissionMissing) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onAction(NotificationsAction.SavePreferences)
        }
    }
}

@Composable
private fun NotificationsHeader(
    state: NotificationsUiState,
    onAction: (NotificationsAction) -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GaiaHeading(stringResource(R.string.gaia_notifications_notifications))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(
                selected = !state.archived,
                enabled = !state.busy,
                onClick = { onAction(NotificationsAction.ShowArchive(false)) },
                label = { Text(stringResource(R.string.gaia_notifications_inbox)) },
            )
            FilterChip(
                selected = state.archived,
                enabled = !state.busy,
                onClick = { onAction(NotificationsAction.ShowArchive(true)) },
                label = { Text(stringResource(R.string.gaia_notifications_archive)) },
            )
            TextButton(
                onClick = { onAction(NotificationsAction.OpenPreferences) },
                enabled = !state.busy && !state.loading,
            ) { Text(stringResource(R.string.gaia_notifications_preferences)) }
        }
        NotificationSelectionActions(state, onAction, onDelete)
        if (state.busy) CircularProgressIndicator()
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { onAction(NotificationsAction.Refresh) }, enabled = !state.busy && !state.loading) {
                Text(stringResource(R.string.gaia_notifications_retry))
            }
        }
    }
}

@Composable
private fun NotificationSelectionActions(
    state: NotificationsUiState,
    onAction: (NotificationsAction) -> Unit,
    onDelete: () -> Unit,
) {
    val enabled = !state.busy && !state.loading
    if (state.selecting) {
        Text(
            stringResource(R.string.gaia_notifications_selected_count, state.selectedIds.size),
            style = MaterialTheme.typography.labelLarge,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!state.archived) {
                Button(
                    onClick = { onAction(NotificationsAction.ArchiveSelected) },
                    enabled = enabled && state.selectedIds.isNotEmpty(),
                ) { Text(stringResource(R.string.gaia_notifications_archive)) }
            }
            TextButton(
                onClick = onDelete,
                enabled = enabled && state.selectedIds.isNotEmpty(),
            ) { Text(stringResource(R.string.gaia_notifications_delete), color = MaterialTheme.colorScheme.error) }
            TextButton(
                onClick = { onAction(NotificationsAction.ClearSelection) },
                enabled = !state.busy,
            ) { Text(stringResource(R.string.gaia_notifications_cancel)) }
        }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = { onAction(NotificationsAction.StartSelection) },
                enabled = enabled && state.items.isNotEmpty(),
            ) { Text(stringResource(R.string.gaia_notifications_select)) }
            if (!state.archived) {
                TextButton(
                    onClick = { onAction(NotificationsAction.MarkAllRead) },
                    enabled = enabled && state.items.any { !it.read },
                ) { Text(stringResource(R.string.gaia_notifications_mark_all_read)) }
            }
        }
    }
}

@Composable
private fun NotificationPreferencesDialog(
    preferences: NotificationPreferences?,
    busy: Boolean,
    onAction: (NotificationsAction) -> Unit,
    onSave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onAction(NotificationsAction.ClosePreferences) },
        title = { Text(stringResource(R.string.gaia_notifications_notification_preferences)) },
        text = {
            GaiaDialogContent {
                preferences?.categories?.toSortedMap()?.forEach { (category, value) ->
                    Column {
                        Text(
                            if (category ==
                                NotificationPreferences.WORKFLOWS
                            ) {
                                stringResource(R.string.gaia_notifications_workflows)
                            } else {
                                category.replace('_', ' ').replaceFirstChar(Char::uppercase)
                            },
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PreferenceToggle("In-app", value.toast, !busy) {
                                onAction(NotificationsAction.TogglePreference(category, "toast"))
                            }
                            PreferenceToggle("Push", value.push, !busy) {
                                onAction(NotificationsAction.TogglePreference(category, "push"))
                            }
                        }
                    }
                } ?: CircularProgressIndicator()
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = !busy) { Text(stringResource(R.string.gaia_notifications_save)) }
        },
        dismissButton = {
            TextButton(
                onClick = { onAction(NotificationsAction.ClosePreferences) },
                enabled = !busy,
            ) { Text(stringResource(R.string.gaia_notifications_cancel)) }
        },
    )
}

@Composable
private fun PreferenceToggle(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier =
            Modifier.heightIn(min = 48.dp).toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = {
                onToggle()
            }),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(label)
    }
}
