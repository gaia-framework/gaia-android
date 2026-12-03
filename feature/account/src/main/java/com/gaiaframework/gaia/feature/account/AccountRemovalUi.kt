package com.gaiaframework.gaia.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.AccountRemovalMode
import com.gaiaframework.gaia.core.ui.NativeAccountVerificationEffect
import kotlinx.coroutines.CancellationException

@Composable
internal fun AccountRemovalSection(viewModel: AccountRemovalViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DisposableEffect(viewModel) { onDispose { viewModel.close() } }
    AccountCard(stringResource(R.string.gaia_removal_heading)) {
        Text(stringResource(R.string.gaia_removal_intro))
        TextButton(onClick = { viewModel.open(AccountRemovalMode.SCHEDULED) }) {
            Text(stringResource(R.string.gaia_removal_delete), color = MaterialTheme.colorScheme.error)
        }
        TextButton(onClick = { viewModel.open(AccountRemovalMode.DUPLICATE) }) {
            Text(stringResource(R.string.gaia_removal_duplicate))
        }
    }
    RemovalVerificationEffects(state, viewModel)
    if (state.mode != null) {
        AccountRemovalDialog(
            state,
            onDismiss = viewModel::close,
            onSubmit = viewModel::submit,
            onRetry = { state.mode?.let(viewModel::open) },
            onVerify = { method, code ->
                when (method) {
                    "passkey" -> viewModel.beginPasskey()
                    "totp" -> viewModel.verifyTotp(code)
                    else -> viewModel.beginFederated(method)
                }
            },
        )
    }
}

@Composable
private fun RemovalVerificationEffects(
    state: AccountRemovalState,
    viewModel: AccountRemovalViewModel,
) {
    val context = LocalContext.current
    val passkeys = remember { PasskeyCredentialManager() }
    LaunchedEffect(state.passkeyRequest) {
        state.passkeyRequest?.let { request ->
            try {
                viewModel.completePasskey(request, passkeys.verifyPasskey(context, request.requestJson))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                viewModel.verificationFailed()
            }
        }
    }
    NativeAccountVerificationEffect(state.nativeRequest, viewModel::completeFederated, viewModel::verificationFailed)
}

@Composable
fun AccountRemovalDialog(
    state: AccountRemovalState,
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> Unit,
    onRetry: () -> Unit,
    onVerify: (String, String) -> Unit,
) {
    val mode = state.mode ?: return
    val draft = remember(mode) { RemovalDraft() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    draft.clearSecrets()
                }
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Dialog(
        onDismissRequest = { if (!state.submitting) onDismiss() },
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                securePolicy = SecureFlagPolicy.SecureOn,
                dismissOnBackPress = !state.submitting,
                dismissOnClickOutside = false,
            ),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            modifier =
                Modifier
                    .imePadding()
                    .padding(16.dp)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth(),
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    stringResource(
                        if (mode == AccountRemovalMode.SCHEDULED) R.string.gaia_removal_delete else R.string.gaia_removal_duplicate,
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Column(
                    Modifier
                        .weight(
                            1f,
                            fill = false,
                        ).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RemovalBody(state, draft, onRetry, onVerify)
                }
                RemovalActions(state, draft.confirmation, draft.password, onDismiss) {
                    val secret = draft.password
                    draft.clearSecrets()
                    onSubmit(draft.confirmation, secret)
                }
            }
        }
    }
}

@Composable
private fun RemovalExplanation(state: AccountRemovalState) {
    val explanation =
        if (state.mode == AccountRemovalMode.SCHEDULED) {
            R.string.gaia_removal_schedule_help
        } else {
            R.string.gaia_removal_duplicate_help
        }
    Text(stringResource(explanation))
    state.profile?.let { Text(it.email, style = MaterialTheme.typography.titleMedium) }
    state.summary?.let {
        Text(stringResource(R.string.gaia_removal_summary, it.conversations, it.integrations, it.apiKeys, it.workspaces))
    }
    state.blockedReason?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (state.finished) Text(stringResource(R.string.gaia_removal_success))
}

@Composable
private fun RemovalVerification(
    state: AccountRemovalState,
    draft: RemovalDraft,
    onVerify: (String, String) -> Unit,
) {
    val enabled = state.ready && state.nativeRequest == null && state.passkeyRequest == null
    if (state.verified) Text(stringResource(R.string.gaia_removal_verified), color = MaterialTheme.colorScheme.primary)
    if (state.hasPassword) {
        OutlinedTextField(
            draft.password,
            { draft.password = it },
            label = { Text(stringResource(R.string.gaia_removal_password)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                ),
            singleLine = true,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    RemovalProviderButtons(state, enabled, onVerify)
    if (state.hasTotp) {
        OutlinedTextField(
            draft.code,
            { draft.code = it },
            label = { Text(stringResource(R.string.gaia_removal_code)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                ),
            singleLine = true,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(onClick = {
            onVerify("totp", draft.code)
            draft.code = ""
        }, enabled = enabled && draft.code.isNotBlank()) {
            Text(stringResource(R.string.gaia_removal_verify_code))
        }
    }
    Text(stringResource(R.string.gaia_removal_verification_help), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun RemovalActions(
    state: AccountRemovalState,
    confirmation: String,
    password: String,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit,
) {
    FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onDismiss, enabled = !state.submitting) { Text(stringResource(R.string.gaia_removal_cancel)) }
        Button(
            onClick = onSubmit,
            enabled = state.ready && confirmation == state.mode?.confirmation && (state.verified || password.isNotEmpty()),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
            val label =
                if (state.mode == AccountRemovalMode.DUPLICATE) {
                    R.string.gaia_removal_permanent
                } else {
                    R.string.gaia_removal_schedule
                }
            Text(stringResource(label))
        }
    }
}

@Composable
private fun RemovalProviderButtons(
    state: AccountRemovalState,
    enabled: Boolean,
    onVerify: (String, String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.profile?.authenticators?.any { it.type == "webauthn" } == true) {
            OutlinedButton(onClick = { onVerify("passkey", "") }, enabled = enabled) { Text(stringResource(R.string.gaia_removal_passkey)) }
        }
        state.federatedProviders.forEach { provider ->
            OutlinedButton(onClick = { onVerify(provider, "") }, enabled = enabled) {
                Text(stringResource(if (provider == "google") R.string.gaia_removal_google else R.string.gaia_removal_microsoft))
            }
        }
    }
}

private class RemovalDraft {
    var confirmation by mutableStateOf("")
    var password by mutableStateOf("")
    var code by mutableStateOf("")

    fun clearSecrets() {
        password = ""
        code = ""
    }
}

@Composable
private fun RemovalBody(
    state: AccountRemovalState,
    draft: RemovalDraft,
    onRetry: () -> Unit,
    onVerify: (String, String) -> Unit,
) {
    val mode = state.mode ?: return
    RemovalExplanation(state)
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (state.profile == null && !state.busy) {
        TextButton(onClick = onRetry) { Text(stringResource(R.string.gaia_removal_retry)) }
    }
    if (state.showVerification) {
        RemovalVerification(state, draft, onVerify)
        OutlinedTextField(
            value = draft.confirmation,
            onValueChange = { draft.confirmation = it },
            label = { Text(stringResource(R.string.gaia_removal_confirmation)) },
            supportingText = { Text(stringResource(R.string.gaia_removal_type, mode.confirmation)) },
            singleLine = true,
            enabled = !state.busy && !state.submitting,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
