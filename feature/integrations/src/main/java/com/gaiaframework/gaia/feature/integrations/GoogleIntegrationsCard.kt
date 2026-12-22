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
import com.gaiaframework.gaia.core.model.GoogleIntegrationAccount
import com.gaiaframework.gaia.core.model.IntegrationCapability
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.feature.integrations.desk.DeskSessionScope

internal val LocalGoogleIntegrations = staticCompositionLocalOf<GoogleIntegrationsViewModel?> { null }

@Composable
fun GoogleIntegrationSessionScope(
    sessionGeneration: Long?,
    content: @Composable () -> Unit,
) {
    val viewModel = hiltViewModel<GoogleIntegrationsViewModel>()
    LaunchedEffect(sessionGeneration, viewModel) { viewModel.authenticatedSession(sessionGeneration) }
    MicrosoftIntegrationSessionScope(sessionGeneration) {
        CompositionLocalProvider(LocalGoogleIntegrations provides viewModel) {
            DeskSessionScope(sessionGeneration, content)
        }
    }
}

@Composable
internal fun GoogleIntegrationsCard(
    provider: AvailableIntegration,
    state: GoogleIntegrationsState,
    viewModel: GoogleIntegrationsViewModel = requireNotNull(LocalGoogleIntegrations.current),
) {
    val capabilities = provider.capabilities.filter { it.id in ConnectedCapabilities.google }.ifEmpty { GOOGLE_CAPABILITY_OPTIONS }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Google", style = MaterialTheme.typography.titleLarge)
                Text("Gmail, Drive, Calendar and Contacts", style = MaterialTheme.typography.bodyMedium)
            }
            if (state.busy) Text("Updating Google connections…")
            if (!provider.enabled) Text("New Google authorization is unavailable. Existing accounts can still be managed or disconnected.")
            Text("Connect Google separately from GAIA sign-in. Choose access for each account; you can connect more than one account.")
            GoogleDataDisclosure()
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.accountsRefreshRequired && !state.busy) Text("Refresh Google before changing saved account access.")
            state.message?.let { Text(it) }
            if (state.accounts.accounts.isNotEmpty()) {
                Text("Connected accounts", style = MaterialTheme.typography.titleMedium)
                state.accounts.accounts.forEach { account ->
                    GoogleAccountCard(account, capabilities, provider.enabled, state, viewModel)
                }
            }
            GoogleConnectControls(capabilities, provider.enabled, state, viewModel)
        }
    }
}

@Composable
private fun GoogleDataDisclosure() {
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
                "When you use Gmail or Drive tools, requested content is sent to your selected AI provider " +
                    "and retained in conversation history. It may be saved as memory or recalled in later chats " +
                    "according to your existing memory and conversation recall settings. " +
                    "Every email send and calendar change requires approval of its exact frozen details in chat.",
            )
            Text(
                "Provider credentials remain on the server. Disconnect here to remove GAIA access; " +
                    "you can also revoke access in your Google account. " +
                    "Disconnecting does not delete previous conversation history or saved memories.",
            )
        }
    }
}

@Composable
private fun GoogleConnectControls(
    capabilities: List<IntegrationCapability>,
    authorizationAvailable: Boolean,
    state: GoogleIntegrationsState,
    viewModel: GoogleIntegrationsViewModel,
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
            GoogleNewAccountPermissions(capabilities, authorizationAvailable, canConnect, state, viewModel)
        }
        TextButton(onClick = viewModel::refresh, enabled = !state.busy) { Text("Refresh Google") }
        if (state.pendingTransaction != null) {
            TextButton(onClick = viewModel::cancel) { Text("Cancel connection") }
        }
    }
}

@Composable
private fun GoogleNewAccountPermissions(
    capabilities: List<IntegrationCapability>,
    authorizationAvailable: Boolean,
    canConnect: Boolean,
    state: GoogleIntegrationsState,
    viewModel: GoogleIntegrationsViewModel,
) {
    Text("Access for a new account", style = MaterialTheme.typography.titleSmall)
    Text("Select the permissions to request from Google.", style = MaterialTheme.typography.bodyMedium)
    IntegrationCapabilityChoices(
        integrationCapabilityGroups(capabilities, GOOGLE_SERVICE_NAMES),
        state.selected,
        canConnect,
        onChange = viewModel::select,
    )
    Button(
        onClick = { viewModel.connect(authorizationAvailable = authorizationAvailable) },
        enabled = canConnect && state.selected.isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Connect Google account") }
}

@Composable
private fun GoogleAccountCard(
    account: GoogleIntegrationAccount,
    capabilities: List<IntegrationCapability>,
    authorizationAvailable: Boolean,
    state: GoogleIntegrationsState,
    viewModel: GoogleIntegrationsViewModel,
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
            GoogleAccountIdentity(account)
            GoogleAccountStatus(account)
            Text("Enabled for GAIA", style = MaterialTheme.typography.titleSmall)
            Text("Turn access on or off for this account.", style = MaterialTheme.typography.bodyMedium)
            IntegrationCapabilityChoices(
                integrationCapabilityGroups(capabilities, GOOGLE_SERVICE_NAMES),
                selected,
                authorizationAvailable && !state.accountActionsBlocked && !account.revocationPending,
                status = { googlePermissionStatus(account, it) },
            ) { capability, checked ->
                selected = if (checked) selected + capability else selected - capability
            }
            GooglePermissionChanges(account, selected, authorizationAvailable && !state.accountActionsBlocked, viewModel) {
                selected = account.enabledCapabilities.toSet()
            }
            HorizontalDivider()
            GoogleAccountDefaults(account, authorizationAvailable && !hasChanges, state, viewModel)
            GoogleCalendarSelection(account, authorizationAvailable && !hasChanges, state, viewModel)
            HorizontalDivider()
            GoogleAccountActions(account, authorizationAvailable && !hasChanges, state, viewModel)
        }
    }
}

private fun googlePermissionStatus(
    account: GoogleIntegrationAccount,
    capability: String,
): String {
    val enabled = if (capability in account.enabledCapabilities) "On" else "Off"
    val granted = if (capability in account.grantedCapabilities) "Granted" else "Consent needed"
    return "Saved access: $enabled - Google permission: $granted"
}

@Composable
private fun GoogleAccountIdentity(account: GoogleIntegrationAccount) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(account.displayName ?: account.providerAccountUsername, style = MaterialTheme.typography.titleMedium)
        Text(account.email ?: account.providerAccountUsername, style = MaterialTheme.typography.bodyMedium)
        Text(
            "Saved access: ${account.enabledCapabilities.size} enabled · ${account.grantedCapabilities.size} granted by Google",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GooglePermissionChanges(
    account: GoogleIntegrationAccount,
    selected: Set<String>,
    available: Boolean,
    viewModel: GoogleIntegrationsViewModel,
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
private fun GoogleCalendarSelection(
    account: GoogleIntegrationAccount,
    available: Boolean,
    state: GoogleIntegrationsState,
    viewModel: GoogleIntegrationsViewModel,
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
private fun GoogleAccountStatus(account: GoogleIntegrationAccount) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (account.revocationPending) {
            Text("Google revocation is pending. Retry disconnect to finish.", color = MaterialTheme.colorScheme.error)
        }
        if (account.reconnectRequired) Text("Reconnect required", color = MaterialTheme.colorScheme.error)
        if (account.missingCapabilities.isNotEmpty()) {
            Text("Reconnect to grant the missing Google permissions.", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun GoogleAccountActions(
    account: GoogleIntegrationAccount,
    authorizationAvailable: Boolean,
    state: GoogleIntegrationsState,
    viewModel: GoogleIntegrationsViewModel,
) {
    var confirmingDisconnect by rememberSaveable { mutableStateOf(false) }
    if (confirmingDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmingDisconnect = false },
            title = { Text("Disconnect account?") },
            text = {
                Text(
                    "Disconnect ${account.email ?: account.providerAccountUsername}? GAIA access will be removed. " +
                        "Previous conversation history and saved memories remain. " +
                        "Google revocation may affect other clients in the same GAIA Google project.",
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
                if (account.revocationPending) "Retry disconnect" else "Disconnect Google account",
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun GoogleAccountDefaults(
    account: GoogleIntegrationAccount,
    authorizationAvailable: Boolean,
    state: GoogleIntegrationsState,
    viewModel: GoogleIntegrationsViewModel,
) {
    Text("Default account", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("gmail", "drive", "calendar", "contacts").forEach { service ->
            if (service == "contacts" && account.grantedCapabilities.none { it.startsWith("contacts.") }) return@forEach
            Column(Modifier.widthIn(min = 140.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GoogleDefaultAction(account, service, authorizationAvailable, state, viewModel)
            }
        }
    }
}

@Composable
private fun GoogleDefaultAction(
    account: GoogleIntegrationAccount,
    service: String,
    authorizationAvailable: Boolean,
    state: GoogleIntegrationsState,
    viewModel: GoogleIntegrationsViewModel,
) {
    val isDefault = state.accounts.defaults[service] == account.providerAccountId || service in account.isDefaultFor
    val available = account.enabledCapabilities.intersect(account.grantedCapabilities.toSet()).any { it.startsWith("$service.") }
    val serviceName = service.replaceFirstChar { it.uppercase() }
    val status = googleDefaultStatus(isDefault, state.accounts.defaults[service])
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
internal fun GoogleExternalEffects(
    url: String?,
    result: NativeExternalReturn?,
    viewModel: GoogleIntegrationsViewModel,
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

private val GOOGLE_SERVICE_NAMES = mapOf("gmail" to "Gmail", "drive" to "Google Drive", "calendar" to "Calendar", "contacts" to "Contacts")
private val GOOGLE_CAPABILITY_OPTIONS =
    listOf(
        IntegrationCapability("gmail.read", "Search and read Gmail"),
        IntegrationCapability("gmail.send", "Send email after approval"),
        IntegrationCapability("drive.read", "Search and read Google Drive"),
        IntegrationCapability("calendar.read", "Read calendars", "Read events and availability."),
        IntegrationCapability("calendar.write", "Change calendar events", "Create, update, cancel or respond only after approval."),
    )

private fun googleDefaultStatus(
    isDefault: Boolean,
    accountId: String?,
): String =
    when {
        isDefault -> "This account"
        accountId == null -> "Not set"
        else -> "Another account"
    }
