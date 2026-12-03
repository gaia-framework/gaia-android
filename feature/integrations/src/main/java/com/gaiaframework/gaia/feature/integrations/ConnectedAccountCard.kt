package com.gaiaframework.gaia.feature.integrations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.IntegrationAccount

@Composable
fun ConnectedAccountCard(
    account: IntegrationAccount,
    state: IntegrationsUiState,
    onAction: (IntegrationsAction) -> Unit,
) {
    var confirmDisconnect by remember(account.id) { mutableStateOf(false) }
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(account.displayName, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.gaia_integrations_account_provider, account.provider, account.authType?.let { " · $it" }.orEmpty()),
            )
            if (account.primary) Text(stringResource(R.string.gaia_integrations_primary), color = MaterialTheme.colorScheme.primary)
            if (account.reconnectRequired) {
                Text(
                    stringResource(R.string.gaia_integrations_reconnect_required),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { onAction(IntegrationsAction.ShowScopes(account)) },
                ) { Text(stringResource(R.string.gaia_integrations_scopes)) }
                if (!account.primary) {
                    TextButton(
                        onClick = { onAction(IntegrationsAction.SetPrimary(account)) },
                        enabled = state.actionKey == null,
                    ) { Text(stringResource(R.string.gaia_integrations_make_primary)) }
                }
                TextButton(
                    onClick = { confirmDisconnect = true },
                    enabled = state.actionKey == null,
                ) { Text(stringResource(R.string.gaia_integrations_disconnect)) }
            }
        }
    }
    if (confirmDisconnect) {
        DisconnectAccountDialog(account.displayName, state.actionKey == null, { confirmDisconnect = false }) {
            confirmDisconnect = false
            onAction(IntegrationsAction.Disconnect(account))
        }
    }
}

@Composable
private fun DisconnectAccountDialog(
    displayName: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gaia_integrations_disconnect_account)) },
        text = { Text(stringResource(R.string.gaia_integrations_disconnect_description, displayName)) },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = enabled) {
                Text(stringResource(R.string.gaia_integrations_disconnect), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_integrations_cancel)) } },
    )
}
