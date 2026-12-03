package com.gaiaframework.gaia.feature.devices

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import com.gaiaframework.gaia.core.ui.GaiaDialogContent

@Composable
internal fun RotatedCredentialDialog(
    deviceKey: String,
    onAction: (DevicesAction) -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { onAction(DevicesAction.DismissCredential) },
        title = { Text(stringResource(R.string.gaia_devices_copy_the_new_credential_now)) },
        text = {
            GaiaDialogContent {
                Text(stringResource(R.string.gaia_devices_credential_description))
                Text(deviceKey, fontFamily = FontFamily.Monospace)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("GAIA device credential", deviceKey))
                },
            ) { Text(stringResource(R.string.gaia_devices_copy)) }
        },
        dismissButton = {
            TextButton(onClick = { onAction(DevicesAction.DismissCredential) }) { Text(stringResource(R.string.gaia_devices_close)) }
        },
    )
}
