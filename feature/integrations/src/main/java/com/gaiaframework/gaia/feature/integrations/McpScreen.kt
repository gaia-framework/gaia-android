package com.gaiaframework.gaia.feature.integrations

import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.model.McpConnections
import com.gaiaframework.gaia.core.model.McpEndpoint

@Composable
internal fun McpScreen(
    onBack: () -> Unit,
    viewModel: McpViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var removal by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    McpConsentEffect(viewModel, state)
    val data = state.connections
    LazyColumn(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TextButton(onClick = onBack) { Text("← Integrations") } }
        item { GaiaHeading("MCP servers") }
        item { TextButton(enabled = !state.busy, onClick = viewModel::refresh) { Text("Refresh") } }
        if (state.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (state.authorizing) {
            item {
                TextButton(onClick = {
                    viewModel.close()
                    viewModel.refresh()
                }) { Text("Cancel authorization") }
            }
        }
        state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        if (data != null) {
            accounts(data, state, viewModel) { removal = it }
            endpoints(data, state, viewModel, viewModel::openEditor) { removal = it }
        }
    }
    state.draft?.let { draft ->
        McpEditor(draft, state, viewModel::updateDraft, viewModel::dismissEditor, viewModel::save)
    }
    removal?.let { (title, action) ->
        AlertDialog(
            onDismissRequest = { removal = null },
            title = { Text(title) },
            text = { Text("This affects your GAIA account on every device.") },
            confirmButton = {
                TextButton(onClick = {
                    removal = null
                    action()
                }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { removal = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun McpCard(
    title: String,
    detail: String,
    actions: @Composable () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium)
            actions()
        }
    }
}

private typealias Confirmation = Pair<String, () -> Unit>

private fun LazyListScope.accounts(
    data: McpConnections,
    state: McpState,
    viewModel: McpViewModel,
    confirm: (Confirmation) -> Unit,
) {
    item { Text("Available accounts", style = MaterialTheme.typography.titleLarge) }
    if (data.accounts.isEmpty()) item { Text("No account providers configured.") }
    items(data.accounts, key = { "account-" + it.id }) { account ->
        McpCard(account.id, if (account.connected) "Connected" else "Not connected") {
            TextButton(enabled = !state.busy, onClick = {
                if (account.connected) {
                    confirm("Disconnect " + account.id + "?" to { viewModel.disconnect(account.id) })
                } else {
                    viewModel.connect(account.id)
                }
            }) { Text(if (account.connected) "Disconnect" else "Connect account") }
        }
    }
}

private fun LazyListScope.endpoints(
    data: McpConnections,
    state: McpState,
    viewModel: McpViewModel,
    edit: (McpEndpoint?) -> Unit,
    confirm: (Confirmation) -> Unit,
) {
    val editable = data.mode == "any-public-https" || data.mode == "approved-origins" && data.origins.isNotEmpty()
    item { Text("Your remote servers", style = MaterialTheme.typography.titleLarge) }
    if (editable) {
        item {
            Button(enabled = !state.busy, onClick = {
                edit(null)
            }) { Text("Add remote server") }
        }
    }
    if (data.endpoints.isEmpty()) {
        item {
            Text(if (editable) "No remote servers connected." else "Personal endpoints are disabled on this deployment.")
        }
    }
    items(data.endpoints, key = { it.id }) { endpoint ->
        McpCard(endpoint.label, endpoint.url + "\n" + endpoint.tools.joinToString(", ")) {
            Row {
                if (editable) {
                    TextButton(enabled = !state.busy, onClick = {
                        edit(endpoint)
                    }) { Text("Edit") }
                }
                TextButton(enabled = !state.busy, onClick = {
                    confirm("Remove " + endpoint.label + "?" to { viewModel.remove(endpoint.id) })
                }) { Text("Remove") }
            }
        }
    }
}

@Composable
private fun McpConsentEffect(
    viewModel: McpViewModel,
    state: McpState,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    DisposableEffect(viewModel) {
        if (viewModel.state.value.connections == null) viewModel.refresh()
        onDispose { if (activity?.isChangingConfigurations != true) viewModel.close() }
    }
    LaunchedEffect(state.authorizationUrl) {
        state.authorizationUrl?.let {
            runCatching { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(it)) }
                .onSuccess { viewModel.launched() }
                .onFailure { viewModel.browserUnavailable() }
        }
    }
}
