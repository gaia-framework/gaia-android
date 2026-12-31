package com.gaiaframework.gaia.feature.integrations

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.model.AvailableIntegration
import com.gaiaframework.gaia.core.model.GithubInstallation
import com.gaiaframework.gaia.core.model.IntegrationAccount
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.core.ui.DeskShortcut
import com.gaiaframework.gaia.core.ui.GaiaDialogContent

@Composable
fun IntegrationsScreen(
    externalReturn: NativeExternalReturn? = null,
    viewModel: IntegrationsViewModel = hiltViewModel(),
    returnToCode: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val googleViewModel = requireNotNull(LocalGoogleIntegrations.current)
    val googleState by googleViewModel.state.collectAsStateWithLifecycle()
    GoogleExternalEffects(googleState.pendingUrl, externalReturn, googleViewModel)
    val microsoftViewModel = requireNotNull(LocalMicrosoftIntegrations.current)
    val microsoftState by microsoftViewModel.state.collectAsStateWithLifecycle()
    MicrosoftExternalEffects(microsoftState.pendingUrl, externalReturn, microsoftViewModel)
    IntegrationExternalEffects(
        pendingUrl = state.pendingUrl,
        externalReturn = externalReturn,
        onAction = viewModel::onAction,
    )
    var selectedProvider by rememberSaveable { mutableStateOf<String?>(null) }
    val pageState = rememberSaveableStateHolder()
    BackHandler(enabled = selectedProvider != null) { selectedProvider = null }
    pageState.SaveableStateProvider(selectedProvider ?: "overview") {
        if (selectedProvider == null) {
            val links = IntegrationLinks({ selectedProvider = it }, returnToCode)
            IntegrationsOverview(state, googleState, microsoftState, links, viewModel::onAction)
        } else if (selectedProvider == "mcp") {
            McpScreen(onBack = { selectedProvider = null })
        } else {
            IntegrationProviderDetail(requireNotNull(selectedProvider), state.available, googleState, microsoftState) {
                selectedProvider = null
            }
        }
    }
    state.scopeAccount?.let { ScopeDialog(it, viewModel::onAction) }
}

private class IntegrationLinks(
    val onOpen: (String) -> Unit,
    val returnToCode: (() -> Unit)?,
)

@Composable
private fun IntegrationsOverview(
    state: IntegrationsUiState,
    googleState: GoogleIntegrationsState,
    microsoftState: MicrosoftIntegrationsState,
    links: IntegrationLinks,
    onAction: (IntegrationsAction) -> Unit,
) {
    val onOpen = links.onOpen
    val otherAccounts = state.accounts.filterNot { it.provider in setOf("google", "microsoft") }
    LazyColumn(
        state = rememberLazyListState(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
    ) {
        item { IntegrationsHeader() }
        item(key = "desk") { DeskShortcut() }
        state.error?.let { item { IntegrationError(it, onAction) } }
        state.message?.let { item { IntegrationMessage(it) } }
        if (state.loading) item { LoadingIntegrations() }
        if (links.returnToCode != null) item { GithubSetup(state, links.returnToCode, onAction) }
        if (state.canManageMcp) {
            item(key = "mcp-servers") {
                GaiaCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("MCP servers", style = MaterialTheme.typography.titleMedium)
                        Text("Connect accounts and manage the remote tools available to you.")
                        TextButton(onClick = { onOpen("mcp") }) { Text("Manage MCP servers") }
                    }
                }
            }
        }
        item(key = "google") { GoogleProviderOverview(state.available, googleState) { onOpen("google") } }
        item(key = "microsoft") { MicrosoftProviderOverview(state.available, microsoftState) { onOpen("microsoft") } }
        if (!state.loading) {
            item { Text("Available", style = MaterialTheme.typography.titleLarge) }
            items(
                state.available.filterNot { it.provider in setOf("google", "microsoft") },
                key = AvailableIntegration::provider,
            ) { provider ->
                AvailableProviderCard(provider, state, onAction)
            }
            item { Text("Connected accounts", style = MaterialTheme.typography.titleLarge) }
            if (otherAccounts.isEmpty()) item { Text("No other connected integration accounts.") }
            items(otherAccounts, key = IntegrationAccount::id) { account ->
                ConnectedAccountCard(account, state, onAction)
            }
            if (links.returnToCode == null) item { GithubInstallations(state, onAction) }
        }
    }
}

@Composable
private fun GoogleProviderOverview(
    available: List<AvailableIntegration>,
    state: GoogleIntegrationsState,
    onOpen: () -> Unit,
) {
    val attention = state.accounts.accounts.any { it.reconnectRequired || it.revocationPending || it.missingCapabilities.isNotEmpty() }
    IntegrationProviderSummary(
        integrationProvider(available, "google"),
        state.accounts.accounts.size,
        state.error ?: state.message ?: if (attention) "An account needs attention. Open Google to review its status." else null,
        onOpen,
    )
}

@Composable
private fun MicrosoftProviderOverview(
    available: List<AvailableIntegration>,
    state: MicrosoftIntegrationsState,
    onOpen: () -> Unit,
) {
    val attention = state.accounts.accounts.any { it.reconnectRequired || it.revocationPending || it.missingCapabilities.isNotEmpty() }
    IntegrationProviderSummary(
        integrationProvider(available, "microsoft"),
        state.accounts.accounts.size,
        state.error ?: state.message ?: if (attention) "An account needs attention. Open Microsoft to review its status." else null,
        onOpen,
    )
}

private fun integrationProvider(
    available: List<AvailableIntegration>,
    provider: String,
): AvailableIntegration =
    available.firstOrNull { it.provider == provider }
        ?: AvailableIntegration(provider, if (provider == "google") "Google" else "Microsoft", null, false, false)

@Composable
private fun IntegrationProviderDetail(
    provider: String,
    available: List<AvailableIntegration>,
    googleState: GoogleIntegrationsState,
    microsoftState: MicrosoftIntegrationsState,
    onBack: () -> Unit,
) {
    LazyColumn(
        state = rememberLazyListState(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
    ) {
        item { TextButton(onClick = onBack, modifier = Modifier.padding(top = 18.dp)) { Text("← Integrations") } }
        item(key = provider) {
            if (provider == "google") {
                GoogleIntegrationsCard(integrationProvider(available, provider), googleState)
            } else {
                MicrosoftIntegrationsCard(integrationProvider(available, provider), microsoftState)
            }
        }
    }
}

@Composable
private fun IntegrationProviderSummary(
    provider: AvailableIntegration,
    accountCount: Int,
    status: String?,
    onOpen: () -> Unit,
) {
    val label = if (provider.provider == "google") "Google" else "Microsoft"
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(
                        "$accountCount ${if (accountCount == 1) "account" else "accounts"}",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            Text(
                if (provider.provider == "google") "Gmail, Google Drive and Calendar" else "Outlook, OneDrive and Calendar",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            status?.let { Text(it) }
            if (!provider.enabled) Text("New authorization is unavailable. Existing accounts can still be managed.")
            Button(onClick = onOpen) { Text("${if (accountCount == 0) "Connect" else "Manage"} $label") }
        }
    }
}

@Composable
private fun IntegrationExternalEffects(
    pendingUrl: String?,
    externalReturn: NativeExternalReturn?,
    onAction: (IntegrationsAction) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(pendingUrl) {
        pendingUrl?.let { url ->
            CustomTabsIntent
                .Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(context, Uri.parse(url))
            onAction(IntegrationsAction.BrowserOpened)
        }
    }
    LaunchedEffect(externalReturn?.generation) {
        externalReturn?.let { onAction(IntegrationsAction.ExternalReturn(it)) }
    }
    DisposableEffect(lifecycleOwner, externalReturn) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && externalReturn == null) {
                    onAction(IntegrationsAction.ExternalReturn())
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun IntegrationsHeader() {
    Column(modifier = Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GaiaHeading(stringResource(R.string.gaia_integrations_integrations))
        Text(stringResource(R.string.gaia_integrations_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AvailableProviderCard(
    provider: AvailableIntegration,
    state: IntegrationsUiState,
    onAction: (IntegrationsAction) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(provider.name, style = MaterialTheme.typography.titleMedium)
            provider.description?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                if (provider.enabled) {
                    stringResource(
                        R.string.gaia_integrations_available,
                    )
                } else {
                    stringResource(R.string.gaia_integrations_unavailable)
                },
                style = MaterialTheme.typography.labelMedium,
            )
            if (provider.enabled) {
                Button(
                    onClick = { onAction(IntegrationsAction.Connect(provider.provider)) },
                    enabled = state.actionKey == null,
                ) {
                    Text(
                        if (state.actionKey ==
                            "connect-${provider.provider}"
                        ) {
                            stringResource(R.string.gaia_integrations_opening)
                        } else {
                            stringResource(R.string.gaia_integrations_connect)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun GithubSetup(
    state: IntegrationsUiState,
    returnToCode: () -> Unit,
    onAction: (IntegrationsAction) -> Unit,
) {
    Column {
        TextButton(onClick = returnToCode) { Text("Return to Code") }
        if (!state.loading) GithubInstallations(state, onAction)
    }
}

@Composable
private fun GithubInstallations(
    state: IntegrationsUiState,
    onAction: (IntegrationsAction) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.gaia_integrations_github_app), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.gaia_integrations_github_description))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { onAction(IntegrationsAction.InstallGithubApp) },
                ) { Text(stringResource(R.string.gaia_integrations_install)) }
                TextButton(
                    onClick = { onAction(IntegrationsAction.DiscoverGithubApps) },
                ) { Text(stringResource(R.string.gaia_integrations_discover)) }
                TextButton(
                    onClick = { onAction(IntegrationsAction.LoadInstallations) },
                ) { Text(stringResource(R.string.gaia_integrations_load)) }
            }
            if (state.loadingInstallations) CircularProgressIndicator()
            state.installations.forEach { installation -> GithubInstallationRow(installation, onAction) }
        }
    }
}

@Composable
private fun GithubInstallationRow(
    installation: GithubInstallation,
    onAction: (IntegrationsAction) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(installation.accountLogin ?: installation.id)
            installation.accountType?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        TextButton(onClick = {
            onAction(IntegrationsAction.LinkInstallation(installation))
        }) { Text(stringResource(R.string.gaia_integrations_link)) }
    }
}

@Composable
private fun ScopeDialog(
    account: IntegrationAccount,
    onAction: (IntegrationsAction) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onAction(IntegrationsAction.DismissScopes) },
        title = { Text(stringResource(R.string.gaia_integrations_value_scopes, account.displayName)) },
        text = { GaiaDialogContent { Text(account.scopes.ifEmpty { listOf("No scopes reported") }.joinToString("\n")) } },
        confirmButton = {
            TextButton(onClick = { onAction(IntegrationsAction.DismissScopes) }) { Text(stringResource(R.string.gaia_integrations_close)) }
        },
    )
}

@Composable
private fun IntegrationError(
    message: String,
    onAction: (IntegrationsAction) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(message, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { onAction(IntegrationsAction.ClearError) }) { Text(stringResource(R.string.gaia_integrations_dismiss)) }
        }
    }
}

@Composable
private fun IntegrationMessage(message: String) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(14.dp),
        )
    }
}

@Composable
private fun LoadingIntegrations() {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}
