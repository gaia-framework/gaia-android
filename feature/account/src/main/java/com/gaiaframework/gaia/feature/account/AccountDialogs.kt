package com.gaiaframework.gaia.feature.account

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.gaiaframework.gaia.core.model.AccountAuthenticator
import com.gaiaframework.gaia.core.model.AccountIdentity
import com.gaiaframework.gaia.core.ui.GaiaDialogContent

private const val CHANGE_PASSWORD_TITLE = "Change password"

@Composable
internal fun AccountDialogs(
    dialog: AccountDialog?,
    onDismiss: () -> Unit,
    onAction: (AccountAction) -> Unit,
) {
    when (dialog) {
        AccountDialog.AddPasskey,
        AccountDialog.AddEmail,
        AccountDialog.ChangePassword,
        AccountDialog.ChangeEmail,
        -> AccountCredentialDialog(dialog, onDismiss, onAction)
        AccountDialog.CompleteTotp,
        AccountDialog.DisableTotp,
        -> AccountTotpDialog(dialog, onDismiss, onAction)
        is AccountDialog.UnlinkIdentity,
        is AccountDialog.RenamePasskey,
        is AccountDialog.RemovePasskey,
        -> AccountIdentityDialog(dialog, onDismiss, onAction)
        null -> Unit
    }
}

@Composable
private fun AccountCredentialDialog(
    dialog: AccountDialog,
    onDismiss: () -> Unit,
    onAction: (AccountAction) -> Unit,
) {
    when (dialog) {
        AccountDialog.AddPasskey ->
            SingleFieldDialog(
                SingleFieldDialogSpec("Add passkey", "Nickname (optional)"),
                onDismiss,
            ) { onAction(AccountAction.StartPasskey(it.ifBlank { null })) }
        AccountDialog.AddEmail ->
            CredentialDialog("Add email sign-in", onDismiss) { first, second ->
                onAction(AccountAction.AddEmailSignIn(first, second))
            }
        AccountDialog.ChangePassword ->
            CredentialDialog(CHANGE_PASSWORD_TITLE, onDismiss) { first, second ->
                onAction(AccountAction.ChangePassword(first, second))
            }
        AccountDialog.ChangeEmail ->
            CredentialDialog("Change account email", onDismiss) { first, second ->
                onAction(AccountAction.RequestEmailChange(first, second.ifBlank { null }))
            }
        else -> Unit
    }
}

@Composable
private fun AccountTotpDialog(
    dialog: AccountDialog,
    onDismiss: () -> Unit,
    onAction: (AccountAction) -> Unit,
) {
    when (dialog) {
        AccountDialog.CompleteTotp ->
            SingleFieldDialog(
                SingleFieldDialogSpec("Verify authenticator", "Six-digit code", keyboardType = KeyboardType.NumberPassword),
                onDismiss,
            ) { onAction(AccountAction.CompleteTotp(it)) }
        AccountDialog.DisableTotp ->
            ConfirmationDialog(
                title = "Disable authenticator app?",
                body = "TOTP sign-in and the current recovery codes will stop working.",
                onDismiss = onDismiss,
                onConfirm = { onAction(AccountAction.DisableTotp) },
            )
        else -> Unit
    }
}

@Composable
private fun AccountIdentityDialog(
    dialog: AccountDialog,
    onDismiss: () -> Unit,
    onAction: (AccountAction) -> Unit,
) {
    when (dialog) {
        is AccountDialog.UnlinkIdentity ->
            ConfirmationDialog(
                title = "Unlink ${dialog.identity.provider}?",
                body = "Existing sessions created with this identity may be revoked.",
                onDismiss = onDismiss,
                onConfirm = { onAction(AccountAction.UnlinkIdentity(dialog.identity.id)) },
            )
        is AccountDialog.RenamePasskey ->
            SingleFieldDialog(
                SingleFieldDialogSpec(
                    title = "Rename passkey",
                    label = stringResource(R.string.gaia_account_nickname),
                    initial = dialog.passkey.nickname.orEmpty(),
                ),
                onDismiss,
            ) { onAction(AccountAction.RenamePasskey(dialog.passkey.id, it)) }
        is AccountDialog.RemovePasskey ->
            ConfirmationDialog(
                title = "Remove passkey?",
                body = "This credential will no longer authorize protected GAIA actions.",
                onDismiss = onDismiss,
                onConfirm = { onAction(AccountAction.RemovePasskey(dialog.passkey.id)) },
            )
        else -> Unit
    }
}

private data class SingleFieldDialogSpec(
    val title: String,
    val label: String,
    val initial: String = "",
    val keyboardType: KeyboardType = KeyboardType.Text,
)

@Composable
private fun SingleFieldDialog(
    spec: SingleFieldDialogSpec,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember(spec.title) { mutableStateOf(spec.initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(spec.title) },
        text = {
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                value = value,
                onValueChange = { value = it },
                label = { Text(spec.label) },
                keyboardOptions = KeyboardOptions(keyboardType = spec.keyboardType),
                visualTransformation = VisualTransformation.None,
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(value)
                onDismiss()
            }) { Text(stringResource(R.string.gaia_account_continue)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_account_cancel)) } },
    )
}

@Composable
private fun CredentialDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var first by remember(title) { mutableStateOf("") }
    var second by remember(title) { mutableStateOf("") }
    val changingPassword = title == CHANGE_PASSWORD_TITLE
    val firstLabel = if (changingPassword) "Current password" else "Email"
    val firstKeyboard = if (changingPassword) KeyboardType.Password else KeyboardType.Email
    val secondLabel =
        when (title) {
            "Change account email" -> "Current password (optional)"
            CHANGE_PASSWORD_TITLE -> "New password"
            else -> "Password"
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            GaiaDialogContent {
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    value = first,
                    onValueChange = { first = it },
                    label = { Text(firstLabel) },
                    keyboardOptions = KeyboardOptions(keyboardType = firstKeyboard),
                    visualTransformation =
                        if (changingPassword) PasswordVisualTransformation() else VisualTransformation.None,
                )
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    value = second,
                    onValueChange = { second = it },
                    label = { Text(secondLabel) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(first, second)
                onDismiss()
            }) { Text(stringResource(R.string.gaia_account_continue)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_account_cancel)) } },
    )
}

@Composable
private fun ConfirmationDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) { Text(stringResource(R.string.gaia_account_confirm), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_account_cancel)) } },
    )
}

internal sealed interface AccountDialog {
    data object AddPasskey : AccountDialog

    data object AddEmail : AccountDialog

    data object ChangePassword : AccountDialog

    data object ChangeEmail : AccountDialog

    data object CompleteTotp : AccountDialog

    data object DisableTotp : AccountDialog

    data class UnlinkIdentity(
        val identity: AccountIdentity,
    ) : AccountDialog

    data class RenamePasskey(
        val passkey: AccountAuthenticator,
    ) : AccountDialog

    data class RemovePasskey(
        val passkey: AccountAuthenticator,
    ) : AccountDialog
}
