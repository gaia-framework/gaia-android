package com.gaiaframework.gaia.feature.code.connection

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
) {
    val route = CodeHandoff.parse(id, binding) ?: return
    val context = LocalContext.current
    var available by remember(id, binding) { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        available = context.packageManager.codeIntent(context.packageName, route) != null
    }
    if (!available) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    OutlinedButton(enabled = enabled, onClick = {
        try {
            val request = context.packageManager.codeIntent(context.packageName, route)
            if (request == null) available = false else launcher.launch(request)
        } catch (_: ActivityNotFoundException) {
            available = false
        } catch (_: SecurityException) {
            available = false
        }
    }) { Text("Open in GAIA Code") }
}
