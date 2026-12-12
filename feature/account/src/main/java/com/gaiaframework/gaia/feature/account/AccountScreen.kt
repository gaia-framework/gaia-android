package com.gaiaframework.gaia.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.model.AccountAuthenticator
import com.gaiaframework.gaia.core.model.AuthorizationSession
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.core.model.TotpEnrollment

@Composable
@Suppress("LongParameterList") // The selected server supplies the browser callback and its return parser.
fun AccountScreen(
    callbackUrl: String,
    parseBrowserReturn: (String) -> NativeExternalReturn?,
    modifier: Modifier = Modifier,
    externalReturn: NativeExternalReturn? = null,
    viewModel: AccountViewModel = hiltViewModel(),
    onOpenApiKeys: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<AccountDialog?>(null) }
    val passkeyCredentials = remember { PasskeyCredentialManager() }

    LaunchedEffect(externalReturn?.generation) {
        externalReturn?.let { viewModel.onAction(AccountAction.ExternalReturn(it)) }
    }
    AccountScreenEffects(
        state = state,
        passkeyCredentials = passkeyCredentials,
        callbackUrl = callbackUrl,
        parseBrowserReturn = parseBrowserReturn,
        onAction = viewModel::onAction,
    )

    AccountContent(state, modifier, viewModel::onAction, onDialog = { dialog = it }, onOpenApiKeys = onOpenApiKeys)
    AccountDialogs(dialog, onDismiss = { dialog = null }, onAction = viewModel::onAction)
    if (state.recoveryCodes.isNotEmpty()) {
        RecoveryCodesDialog(
            state.recoveryCodes,
            onDismiss = { viewModel.onAction(AccountAction.DismissRecoveryCodes) },
        )
    }
}

@Composable
private fun AccountContent(
    state: AccountUiState,
    modifier: Modifier,
    onAction: (AccountAction) -> Unit,
    onDialog: (AccountDialog) -> Unit,
    onOpenApiKeys: (() -> Unit)?,
) {
    val passkeys =
        state.profile
            ?.authenticators
            .orEmpty()
            .filter { it.type == "webauthn" }
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { AccountHeader(state, onAction) }
        state.profile?.let { profile ->
            item { ProfileNameEditor(profile, state.busy) { onAction(AccountAction.UpdateName(it)) } }
        }
        if (onOpenApiKeys != null) {
            item {
                TextButton(onClick = onOpenApiKeys, modifier = Modifier.padding(horizontal = 20.dp)) {
                    Text(stringResource(R.string.gaia_account_api_keys))
                }
            }
        }
        item {
            SignInMethodsSection(
                identities = state.profile?.identities.orEmpty(),
                capabilities = state.capabilities,
                busy = state.busy,
                onAction = onAction,
                onDialog = onDialog,
            )
        }
        if (state.capabilities?.passkeyEnabled != false) {
            item { PasskeyHeader(passkeys.isNotEmpty(), onAdd = { onDialog(AccountDialog.AddPasskey) }) }
            items(passkeys, key = AccountAuthenticator::id) { passkey ->
                PasskeyCard(passkey, onDialog = onDialog)
            }
        }
        item { TotpSection(state, onAction, onDialog) }
        item {
            ExternalAccountsSection(
                identities = state.profile?.identities.orEmpty(),
                busy = state.busy,
                onAction = onAction,
                onDialog = onDialog,
            )
        }
        item {
            AuditIdentitySection(
                identities = state.profile?.identities.orEmpty(),
                onDialog = onDialog,
            )
        }
        item { SecuritySection(state, onDialog = onDialog, onAction = onAction) }
        accountSessions(state, onAction)
    }
}

@Composable
private fun AccountHeader(
    state: AccountUiState,
    onAction: (AccountAction) -> Unit,
) {
    Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
        GaiaHeading(stringResource(R.string.gaia_account_account_access))
        Text(
            state.profile?.email ?: "Canonical identity and secure sign-in methods",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.loading || state.busy) CircularProgressIndicator(modifier = Modifier.padding(top = 12.dp))
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.requiresPasskeyVerification) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    onClick = { onAction(AccountAction.BeginPasskeyVerification) },
                    enabled = !state.busy && state.pendingIdentityLink == null && !state.awaitingExternalReturn,
                ) { Text(stringResource(R.string.gaia_account_verify_with_passkey)) }
                TextButton(
                    onClick = { onAction(AccountAction.CancelPasskeyVerification) },
                ) { Text(stringResource(R.string.gaia_account_cancel)) }
            }
        }
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    }
}

@Composable
private fun PasskeyHeader(
    hasPasskeys: Boolean,
    onAdd: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.gaia_account_passkeys), style = MaterialTheme.typography.titleLarge)
        Button(onClick = onAdd) {
            Text(if (hasPasskeys) stringResource(R.string.gaia_account_add_another) else stringResource(R.string.gaia_account_add_passkey))
        }
    }
}

@Composable
private fun PasskeyCard(
    passkey: AccountAuthenticator,
    onDialog: (AccountDialog) -> Unit,
) {
    AccountCard(passkey.nickname ?: passkey.authenticatorName ?: "Passkey") {
        Text(passkey.provider ?: "WebAuthn", style = MaterialTheme.typography.bodySmall)
        Text(
            if (passkey.backedUp ==
                true
            ) {
                stringResource(R.string.gaia_account_synced_credential)
            } else {
                stringResource(R.string.gaia_account_device_credential)
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(
                onClick = { onDialog(AccountDialog.RenamePasskey(passkey)) },
            ) { Text(stringResource(R.string.gaia_account_rename)) }
            TextButton(onClick = { onDialog(AccountDialog.RemovePasskey(passkey)) }) { Text(stringResource(R.string.gaia_account_remove)) }
        }
    }
}

@Composable
private fun TotpSection(
    state: AccountUiState,
    onAction: (AccountAction) -> Unit,
    onDialog: (AccountDialog) -> Unit,
) {
    AccountCard("Authenticator app") {
        val status = state.totpStatus
        Text(
            if (status?.enrolled ==
                true
            ) {
                stringResource(R.string.gaia_account_enabled)
            } else {
                stringResource(R.string.gaia_account_not_enrolled)
            },
        )
        if (status?.enrolled == true) {
            Text(
                pluralStringResource(
                    R.plurals.gaia_account_recovery_codes_remaining,
                    status.backupCodesRemaining,
                    status.backupCodesRemaining,
                ),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { onAction(AccountAction.RegenerateRecoveryCodes) }) {
                    Text(stringResource(R.string.gaia_account_new_recovery_codes))
                }
                TextButton(onClick = { onDialog(AccountDialog.DisableTotp) }) { Text(stringResource(R.string.gaia_account_disable)) }
            }
        } else if (state.totpEnrollment == null) {
            Button(onClick = { onAction(AccountAction.StartTotp) }) { Text(stringResource(R.string.gaia_account_set_up_authenticator)) }
        } else {
            TotpEnrollmentDetails(state.totpEnrollment, onDialog)
        }
    }
}

@Composable
private fun TotpEnrollmentDetails(
    enrollment: TotpEnrollment,
    onDialog: (AccountDialog) -> Unit,
) {
    Text(stringResource(R.string.gaia_account_issuer_value, enrollment.issuer))
    Text(stringResource(R.string.gaia_account_account_value, enrollment.accountName))
    Text(stringResource(R.string.gaia_account_secret_value, enrollment.secret), style = MaterialTheme.typography.bodySmall)
    Button(onClick = { onDialog(AccountDialog.CompleteTotp) }) { Text(stringResource(R.string.gaia_account_enter_verification_code)) }
}

@Composable
private fun SecuritySection(
    state: AccountUiState,
    onDialog: (AccountDialog) -> Unit,
    onAction: (AccountAction) -> Unit,
) {
    AccountCard("Account security") {
        OutlinedButton(onClick = { onDialog(AccountDialog.ChangePassword) }) { Text(stringResource(R.string.gaia_account_change_password)) }
        if (state.capabilities?.accountEmailChangeEnabled != false) {
            OutlinedButton(
                onClick = { onDialog(AccountDialog.ChangeEmail) },
            ) { Text(stringResource(R.string.gaia_account_change_account_email)) }
        }
        if (state.emailChange?.status == "pending") {
            Text(stringResource(R.string.gaia_account_pending_value, state.emailChange.email.orEmpty()))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onAction(AccountAction.ResendEmailChange) }) { Text(stringResource(R.string.gaia_account_resend)) }
                TextButton(onClick = { onAction(AccountAction.CancelEmailChange) }) { Text(stringResource(R.string.gaia_account_cancel)) }
            }
        }
    }
}

@Composable
private fun SessionsHeader(
    count: Int,
    onAction: (AccountAction) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.gaia_account_authorization_sessions_value, count), style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = { onAction(AccountAction.RevokeOtherSessions) }) { Text(stringResource(R.string.gaia_account_revoke_others)) }
    }
}

@Composable
private fun SessionCard(
    session: AuthorizationSession,
    onAction: (AccountAction) -> Unit,
) {
    AccountCard(session.clientLabel) {
        Text(stringResource(R.string.gaia_account_session_assurance, session.assuranceLevel, if (session.current) " · This device" else ""))
        SessionActivity(session)
        if (!session.current) {
            TextButton(
                onClick = { onAction(AccountAction.RevokeSession(session.id)) },
            ) { Text(stringResource(R.string.gaia_account_revoke)) }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.accountSessions(
    state: AccountUiState,
    onAction: (AccountAction) -> Unit,
) {
    item { AccountRemovalSection() }
    item { SessionsHeader(state.sessions.size, onAction) }
    items(state.sessions, key = AuthorizationSession::id) { session -> SessionCard(session, onAction) }
}
