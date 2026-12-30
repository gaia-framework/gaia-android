package com.gaiaframework.gaia.feature.code.connection

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.gaiaframework.code.CodeHandoff

internal fun PackageManager.codeIntent(
    caller: String,
    route: CodeHandoff,
): Intent? {
    if (checkSignatures(caller, CodeHandoff.PACKAGE) != PackageManager.SIGNATURE_MATCH) return null
    val intent = Intent(CodeHandoff.ACTION).setClassName(CodeHandoff.PACKAGE, CodeHandoff.ACTIVITY)
    if (intent.resolveActivityInfo(this, 0)?.exported != true) return null
    return intent.putExtra(CodeHandoff.SESSION, route.sessionId).putExtra(CodeHandoff.BINDING, route.serverBinding)
}

@Composable
internal fun OpenCode(
    id: String,
    binding: String?,
    enabled: Boolean,
    canPair: Boolean = false,
) {
    val route = CodeHandoff.parse(id, binding)
    val context = LocalContext.current
    var available by remember(id, binding) { mutableStateOf<Boolean?>(null) }
    var help by remember(id, binding) { mutableStateOf(false) }
    key(id, binding) {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            available = route != null && context.packageManager.codeIntent(context.packageName, route) != null
        }
    }
    if (help) ManualOpen(canPair) { help = false }
    if (available != true || route == null) {
        if (available == false) {
            TextButton(enabled = enabled, onClick = { help = true }) { Text("How to open in GAIA Code") }
        }
        return
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    OutlinedButton(enabled = enabled, onClick = {
        try {
            val request = context.packageManager.codeIntent(context.packageName, route)
            if (request != null) {
                launcher.launch(request)
                return@OutlinedButton
            }
        } catch (_: ActivityNotFoundException) {
            // The app may have been removed after the availability check.
        } catch (_: SecurityException) {
            // The installed app may have changed its signature or permissions.
        }
        available = false
        help = true
    }) { Text("Open in GAIA Code") }
}

@Composable
private fun ManualOpen(
    canPair: Boolean,
    dismiss: () -> Unit,
) {
    val setup =
        if (canPair) {
            "To connect a new device, choose Pair on the Code session list and enter the pairing code in GAIA Code."
        } else {
            "If you need to pair a device, ask your administrator for pairing access."
        }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Open this session manually") },
        text = { Text("Open GAIA Code on a device paired to the same account and server. Search for this session by title.\n\n$setup") },
        confirmButton = { TextButton(onClick = dismiss) { Text("Done") } },
    )
}
