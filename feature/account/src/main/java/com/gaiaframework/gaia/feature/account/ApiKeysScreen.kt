package com.gaiaframework.gaia.feature.account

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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.model.ApiKeySecret
import com.gaiaframework.gaia.core.model.PersonalApiKey
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.GaiaSensitiveCopyButton
import com.gaiaframework.gaia.core.ui.displayTimestamp

@Composable
fun ApiKeysScreen(viewModel: ApiKeysViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onAction(ApiKeysAction.HideSecret) }
    DisposableEffect(viewModel) { onDispose { viewModel.onAction(ApiKeysAction.HideSecret) } }
    ApiKeysContent(state, viewModel::onAction)
}

@Composable
fun ApiKeysContent(
    state: ApiKeysUiState,
    onAction: (ApiKeysAction) -> Unit,
) {
    val enabled = !state.busy && !state.loading
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ApiKeysHeader(state, onAction) }
        if (!state.loading && state.keys.isEmpty()) item { Text(stringResource(R.string.gaia_account_no_api_keys)) }
        items(state.keys, key = { it.id }) { key -> ApiKeyCard(key, enabled, onAction) }
    }
    if (state.creating) CreateApiKeyDialog(state, onAction)
    if (state.revokeCandidate != null) RevokeApiKeyDialog(state, onAction)
    state.secret?.let { ApiKeyRevealDialog(it) { onAction(ApiKeysAction.HideSecret) } }
}

@Composable
private fun ApiKeysHeader(
    state: ApiKeysUiState,
    onAction: (ApiKeysAction) -> Unit,
) {
    val enabled = !state.busy && !state.loading
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GaiaHeading(stringResource(R.string.gaia_account_api_keys))
        Text(stringResource(R.string.gaia_account_api_keys_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = enabled, onClick = { onAction(ApiKeysAction.New) }) { Text(stringResource(R.string.gaia_account_create_key)) }
            TextButton(
                enabled = enabled,
                onClick = { onAction(ApiKeysAction.Refresh) },
            ) { Text(stringResource(R.string.gaia_account_refresh_keys)) }
        }
        if (state.loading || state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun ApiKeyCard(
    key: PersonalApiKey,
    enabled: Boolean,
    onAction: (ApiKeysAction) -> Unit,
) {
    GaiaCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(key.name, style = MaterialTheme.typography.titleMedium)
                key.createdAt?.let {
                    Text(
                        stringResource(R.string.gaia_account_key_created, displayTimestamp(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    stringResource(
                        R.string.gaia_account_key_last_used,
                        key.lastUsedAt?.let(::displayTimestamp) ?: stringResource(R.string.gaia_account_key_never),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GaiaIconButton(stringResource(R.string.gaia_account_revoke_key), Icons.Outlined.DeleteOutline, {
                onAction(ApiKeysAction.RequestRevoke(key))
            }, enabled = enabled)
        }
    }
}

@Composable
private fun RevokeApiKeyDialog(
    state: ApiKeysUiState,
    onAction: (ApiKeysAction) -> Unit,
) {
    val key = state.revokeCandidate ?: return
    AlertDialog(
        onDismissRequest = { if (!state.busy) onAction(ApiKeysAction.Dismiss) },
        icon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.gaia_account_revoke_key)) },
        text = { Text(stringResource(R.string.gaia_account_revoke_key_description, key.name)) },
        confirmButton = {
            TextButton(enabled = !state.busy && !state.loading, onClick = {
                onAction(ApiKeysAction.Revoke)
            }) { Text(stringResource(R.string.gaia_account_revoke_key), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(enabled = !state.busy, onClick = {
                onAction(ApiKeysAction.Dismiss)
            }) { Text(stringResource(R.string.gaia_account_key_cancel)) }
        },
    )
}

@Composable
private fun CreateApiKeyDialog(
    state: ApiKeysUiState,
    onAction: (ApiKeysAction) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) onAction(ApiKeysAction.Dismiss) },
        icon = { Icon(Icons.Outlined.Key, contentDescription = null) },
        title = { Text(stringResource(R.string.gaia_account_create_key)) },
        text = {
            GaiaDialogContent {
                Text(stringResource(R.string.gaia_account_key_name_hint))
                OutlinedTextField(
                    state.name,
                    { onAction(ApiKeysAction.Name(it)) },
                    label = { Text(stringResource(R.string.gaia_account_key_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !state.busy,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !state.busy && state.name.isNotBlank(), onClick = {
                onAction(ApiKeysAction.Create)
            }) { Text(stringResource(R.string.gaia_account_create_key)) }
        },
        dismissButton = {
            TextButton(enabled = !state.busy, onClick = {
                onAction(ApiKeysAction.Dismiss)
            }) { Text(stringResource(R.string.gaia_account_key_cancel)) }
        },
    )
}

@Composable
private fun ApiKeyRevealDialog(
    secret: ApiKeySecret,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.gaia_account_key_reveal_title)) },
        text = {
            GaiaDialogContent {
                Text(stringResource(R.string.gaia_account_key_reveal_hint))
                Text(secret.reveal(), style = MaterialTheme.typography.bodyMedium)
                GaiaSensitiveCopyButton(secret.reveal())
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_account_key_done)) } },
    )
}
