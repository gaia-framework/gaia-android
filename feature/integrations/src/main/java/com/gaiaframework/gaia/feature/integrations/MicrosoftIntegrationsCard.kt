package com.gaiaframework.gaia.feature.integrations

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gaiaframework.gaia.core.model.AvailableIntegration
import com.gaiaframework.gaia.core.model.ConnectedCapabilities
import com.gaiaframework.gaia.core.model.IntegrationCapability
import com.gaiaframework.gaia.core.model.MicrosoftIntegrationAccount
import com.gaiaframework.gaia.core.model.NativeExternalReturn

internal val LocalMicrosoftIntegrations = staticCompositionLocalOf<MicrosoftIntegrationsViewModel?> { null }

@Composable
fun MicrosoftIntegrationSessionScope(
    sessionGeneration: Long?,
    content: @Composable () -> Unit,
) {
    val viewModel = hiltViewModel<MicrosoftIntegrationsViewModel>()
    LaunchedEffect(sessionGeneration, viewModel) { viewModel.authenticatedSession(sessionGeneration) }
    CompositionLocalProvider(LocalMicrosoftIntegrations provides viewModel, content = content)
}

@Composable
internal fun MicrosoftIntegrationsCard(
    provider: AvailableIntegration,
    state: MicrosoftIntegrationsState,
    viewModel: MicrosoftIntegrationsViewModel = requireNotNull(LocalMicrosoftIntegrations.current),
) {
    val capabilities = provider.capabilities.filter { it.id in ConnectedCapabilities.microsoft }.ifEmpty { MICROSOFT_CAPABILITY_OPTIONS }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Microsoft", style = MaterialTheme.typography.titleLarge)
                Text("Outlook, OneDrive, Calendar and Contacts · personal and work accounts", style = MaterialTheme.typography.bodyMedium)
            }
            if (state.busy) Text("Updating Microsoft connections…")
            if (!provider.enabled) {
                Text("New Microsoft authorization is unavailable. Existing accounts can still be managed or disconnected.")
            }
            Text("Connect Microsoft separately from GAIA sign-in. Choose access for each account; you can connect more than one account.")
            MicrosoftDataDisclosure()
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.accountsRefreshRequired && !state.busy) Text("Refresh Microsoft before changing saved account access.")
            state.message?.let { Text(it) }
            if (state.accounts.accounts.isNotEmpty()) {
                Text("Connected accounts", style = MaterialTheme.typography.titleMedium)
                state.accounts.accounts.forEach { account ->
                    MicrosoftAccountCard(account, capabilities, provider.enabled, state, viewModel)
                }
            }
            MicrosoftConnectControls(capabilities, provider.enabled, state, viewModel)
        }
    }
}

@Composable
private fun MicrosoftDataDisclosure() {
    var expanded by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Requested content is shared with your selected AI provider and kept in chat history. " +
                "Existing memory settings apply. Review each email, calendar change and Desk action before it takes effect.",
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "Hide data and privacy details" else "Data and privacy details")
        }
        if (expanded) {
            Text(
                "When you use Outlook or OneDrive tools, requested content is sent to your selected AI provider " +
                    "and retained in conversation history. It may be saved as memory or recalled in later chats " +
                    "according to your existing memory and conversation recall settings. " +
                    "Every email send and calendar change requires approval of its exact frozen details in chat.",
            )
            Text(
                "Provider credentials remain on the server. Disconnect here to remove GAIA access; " +
                    "you can also revoke access in your Microsoft account. " +
                    "Disconnecting does not delete previous conversation history or saved memories.",
            )
        }
    }
}

@Composable
private fun MicrosoftConnectControls(
    capabilities: List<IntegrationCapability>,
    authorizationAvailable: Boolean,
    state: MicrosoftIntegrationsState,
    viewModel: MicrosoftIntegrationsViewModel,
) {
    val canConnect = authorizationAvailable && !state.accountActionsBlocked && state.pendingTransaction == null
    var expanded by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider()
        if (state.accounts.accounts.isNotEmpty()) {
            OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                Text(if (expanded) "Hide new account setup" else "Connect another account")
            }
        }
        if (state.accounts.accounts.isEmpty() || expanded || state.pendingTransaction != null) {
            MicrosoftNewAccountPermissions(capabilities, authorizationAvailable, canConnect, state, viewModel)
        }
        TextButton(onClick = viewModel::refresh, enabled = !state.busy) { Text("Refresh Microsoft") }
        if (state.pendingTransaction != null) {
            TextButton(onClick = viewModel::cancel) { Text("Cancel connection") }
        }
    }
}

@Composable
private fun MicrosoftNewAccountPermissions(
    capabilities: List<IntegrationCapability>,
    authorizationAvailable: Boolean,
    canConnect: Boolean,
    state: MicrosoftIntegrationsState,
    viewModel: MicrosoftIntegrationsViewModel,
) {
    Text("Access for a new account", style = MaterialTheme.typography.titleSmall)
    Text("Select the permissions to request from Microsoft.", style = MaterialTheme.typography.bodyMedium)
    IntegrationCapabilityChoices(
        integrationCapabilityGroups(capabilities, MICROSOFT_SERVICE_NAMES),
        state.selected,
        canConnect,
        onChange = viewModel::select,
    )
    Button(
        onClick = { viewModel.connect(authorizationAvailable = authorizationAvailable) },
        enabled = canConnect && state.selected.isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Connect Microsoft account") }
}

@Composable
private fun MicrosoftAccountCard(
    account: MicrosoftIntegrationAccount,
    capabilities: List<IntegrationCapability>,
    authorizationAvailable: Boolean,
    state: MicrosoftIntegrationsState,
    viewModel: MicrosoftIntegrationsViewModel,
) {
    var selected by rememberSaveable(account.providerAccountId, account.enabledCapabilities) {
        mutableStateOf(account.enabledCapabilities.toSet())
    }
    val hasChanges = selected != account.enabledCapabilities.toSet()
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MicrosoftAccountIdentity(account)
            MicrosoftAccountStatus(account)
            Text("Enabled for GAIA", style = MaterialTheme.typography.titleSmall)
            Text("Turn access on or off for this account.", style = MaterialTheme.typography.bodyMedium)
            IntegrationCapabilityChoices(
                integrationCapabilityGroups(capabilities, MICROSOFT_SERVICE_NAMES),
                selected,
                authorizationAvailable && !state.accountActionsBlocked && !account.revocationPending,
                status = { microsoftPermissionStatus(account, it) },
            ) { capability, checked ->
                selected = if (checked) selected + capability else selected - capability
            }
            MicrosoftPermissionChanges(account, selected, authorizationAvailable && !state.accountActionsBlocked, viewModel) {
                selected = account.enabledCapabilities.toSet()
            }
            HorizontalDivider()
            MicrosoftAccountDefaults(account, authorizationAvailable && !hasChanges, state, viewModel)
            MicrosoftCalendarSelection(account, authorizationAvailable && !hasChanges, state, viewModel)
            HorizontalDivider()
            MicrosoftAccountActions(account, authorizationAvailable && !hasChanges, state, viewModel)
        }
    }
}

private fun microsoftPermissionStatus(
    account: MicrosoftIntegrationAccount,
    capability: String,
): String {
    val enabled = if (capability in account.enabledCapabilities) "On" else "Off"
    val granted = if (capability in account.grantedCapabilities) "Granted" else "Consent needed"
    return "Saved access: $enabled - Microsoft permission: $granted"
}

@Composable
private fun MicrosoftAccountIdentity(account: MicrosoftIntegrationAccount) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(account.displayName ?: account.providerAccountUsername, style = MaterialTheme.typography.titleMedium)
        Text(account.email ?: account.providerAccountUsername, style = MaterialTheme.typography.bodyMedium)
        Text(
            "Saved access: ${account.enabledCapabilities.size} enabled · ${account.grantedCapabilities.size} granted by Microsoft",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        account.accountKind?.let { kind ->
            Text(if (kind == "organization") "Work or school account" else "Personal Microsoft account")
        }
    }
}

@Composable
private fun MicrosoftPermissionChanges(
    account: MicrosoftIntegrationAccount,
    selected: Set<String>,
    available: Boolean,
    viewModel: MicrosoftIntegrationsViewModel,
    cancel: () -> Unit,
) {
    if (selected == account.enabledCapabilities.toSet()) return
    val canSave = available && !account.revocationPending
    Text("Unsaved permission changes")
    TextButton(onClick = cancel) { Text("Cancel changes") }
    Button(onClick = { viewModel.saveCapabilities(account, selected) }, enabled = canSave) {
        Text("Save enabled access")
    }
    OutlinedButton(
        onClick = { viewModel.connect(account.copy(enabledCapabilities = selected.toList()), available) },
        enabled = canSave && selected.isNotEmpty(),
    ) { Text("Save and grant selected access") }
}

@Composable
private fun MicrosoftCalendarSelection(
    account: MicrosoftIntegrationAccount,
    available: Boolean,
    state: MicrosoftIntegrationsState,
    viewModel: MicrosoftIntegrationsViewModel,
) {
    if (!account.hasCalendarAccess) return
    val canSelect = available && !state.accountActionsBlocked && !account.reconnectRequired && !account.revocationPending
    val calendars = state.calendars[account.providerAccountId].orEmpty()
    val name = calendars.firstOrNull { it.id == account.preferredCalendarId }?.name
    Text("Preferred calendar: ${name ?: account.preferredCalendarId ?: "Not selected"}")
    TextButton(onClick = { viewModel.loadCalendars(account) }, enabled = canSelect) { Text("Choose calendar") }
    calendars.forEach { calendar ->
        TextButton(onClick = { viewModel.defaultCalendar(account, calendar.id) }, enabled = canSelect) { Text(calendar.label) }
    }
}

@Composable
private fun MicrosoftAccountStatus(account: MicrosoftIntegrationAccount) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (account.revocationPending) {
            Text("Microsoft revocation is pending. Retry disconnect to finish.", color = MaterialTheme.colorScheme.error)
        }
        if (account.reconnectRequired) Text("Reconnect required", color = MaterialTheme.colorScheme.error)
        if (account.missingCapabilities.isNotEmpty()) {
            Text("Reconnect to grant the missing Microsoft permissions.", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun MicrosoftAccountActions(
    account: MicrosoftIntegrationAccount,
    authorizationAvailable: Boolean,
    state: MicrosoftIntegrationsState,
    viewModel: MicrosoftIntegrationsViewModel,
) {
    var confirmingDisconnect by rememberSaveable { mutableStateOf(false) }
    if (confirmingDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmingDisconnect = false },
            title = { Text("Disconnect account?") },
            text = {
                Text(
                    "Disconnect ${account.email ?: account.providerAccountUsername}? GAIA access will be removed. " +
                        "Previous conversation history and saved memories remain.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDisconnect = false
                    viewModel.disconnect(account)
                }) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { confirmingDisconnect = false }) { Text("Cancel") } },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Connection", style = MaterialTheme.typography.titleSmall)
        OutlinedButton(
            onClick = { viewModel.connect(account, authorizationAvailable) },
            enabled =
                authorizationAvailable &&
                    !state.accountActionsBlocked &&
                    state.pendingTransaction == null &&
                    !account.revocationPending &&
                    account.enabledCapabilities.isNotEmpty(),
        ) {
            Text("Reconnect")
        }
        TextButton(onClick = { confirmingDisconnect = true }, enabled = !state.accountActionsBlocked) {
            Text(
                if (account.revocationPending) "Retry disconnect" else "Disconnect Microsoft account",
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun MicrosoftAccountDefaults(
    account: MicrosoftIntegrationAccount,
    authorizationAvailable: Boolean,
    state: MicrosoftIntegrationsState,
    viewModel: MicrosoftIntegrationsViewModel,
) {
    Text("Default account", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("outlook", "onedrive", "calendar", "contacts").forEach { service ->
            if (service == "contacts" && account.grantedCapabilities.none { it.startsWith("contacts.") }) return@forEach
            Column(Modifier.widthIn(min = 140.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MicrosoftDefaultAction(account, service, authorizationAvailable, state, viewModel)
            }
        }
    }
}

@Composable
private fun MicrosoftDefaultAction(
    account: MicrosoftIntegrationAccount,
    service: String,
    authorizationAvailable: Boolean,
    state: MicrosoftIntegrationsState,
    viewModel: MicrosoftIntegrationsViewModel,
) {
    val isDefault = state.accounts.defaults[service] == account.providerAccountId || service in account.isDefaultFor
    val available = account.enabledCapabilities.intersect(account.grantedCapabilities.toSet()).any { it.startsWith("$service.") }
    val serviceName = service.replaceFirstChar { it.uppercase() }
    val status = microsoftDefaultStatus(isDefault, state.accounts.defaults[service])
    Text("$serviceName default: $status")
    if (isDefault) {
        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(
                "Default for $serviceName",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        return
    }
    TextButton(
        onClick = { viewModel.default(account, service) },
        enabled =
            authorizationAvailable &&
                !state.accountActionsBlocked &&
                !isDefault &&
                available &&
                !account.reconnectRequired &&
                !account.revocationPending,
    ) {
        Text("Use for $serviceName")
    }
}

@Composable
internal fun MicrosoftExternalEffects(
    url: String?,
    result: NativeExternalReturn?,
    viewModel: MicrosoftIntegrationsViewModel,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(url) {
        url?.let {
            runCatching {
                CustomTabsIntent
                    .Builder()
                    .setShowTitle(true)
                    .build()
                    .launchUrl(context, Uri.parse(it))
            }.onFailure { viewModel.cancel() }
            viewModel.browserOpened()
        }
    }
    LaunchedEffect(result?.generation) { result?.let(viewModel::externalReturn) }
    DisposableEffect(owner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) viewModel.externalReturn(null)
            }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

private val MICROSOFT_SERVICE_NAMES =
    mapOf(
        "outlook" to "Outlook",
        "onedrive" to "OneDrive",
        "calendar" to "Calendar",
        "contacts" to "Contacts",
    )
private val MICROSOFT_CAPABILITY_OPTIONS =
    listOf(
        IntegrationCapability("outlook.read", "Search and read Outlook"),
        IntegrationCapability("outlook.send", "Send email after approval"),
        IntegrationCapability("onedrive.read", "Search and read Microsoft OneDrive"),
        IntegrationCapability("calendar.read", "Read calendars", "Read events and availability."),
        IntegrationCapability("calendar.write", "Change calendar events", "Create, update, cancel or respond only after approval."),
    )

private fun microsoftDefaultStatus(
    isDefault: Boolean,
    accountId: String?,
): String =
    when {
        isDefault -> "This account"
        accountId == null -> "Not set"
        else -> "Another account"
    }
