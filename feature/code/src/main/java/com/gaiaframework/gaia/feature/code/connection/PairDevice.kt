package com.gaiaframework.gaia.feature.code.connection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.gaiaframework.code.CodePairing
import com.gaiaframework.gaia.feature.code.CodeViewModel
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException

private const val PAIR_LABEL = "Pair GAIA Code"

@Composable
internal fun PairDevice(
    model: CodeViewModel,
    enabled: Boolean,
    showLabel: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    if (showLabel) {
        TextButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Devices, PAIR_LABEL, Modifier.size(20.dp))
            Text("Pair", Modifier.padding(start = 6.dp).clearAndSetSemantics {})
        }
    } else {
        IconButton(modifier = Modifier.size(48.dp), onClick = { open = true }, enabled = enabled) {
            Icon(Icons.Outlined.Devices, PAIR_LABEL)
        }
    }
    if (open) {
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { open = false }
        PairingDialog(model, onClose = { open = false })
    }
}

@Composable
private fun PairingDialog(
    model: CodeViewModel,
    onClose: () -> Unit,
) {
    var requested by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    if (manage) {
        DeviceDialog(model, onClose)
        return
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onClose,
        title = { Text(PAIR_LABEL) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Only enter this code in GAIA Code on a device you trust. Pairing gives it access to your coding sessions.")
                TextButton(onClick = { manage = true }) { Text("Paired devices") }
                if (requested) androidx.compose.runtime.key(generation) { PairingCode(model) { generation++ } }
            }
        },
        confirmButton = {
            if (requested) {
                Button(onClick = onClose) { Text("Done") }
            } else {
                Button(onClick = { requested = true }) { Text("Get pairing code") }
            }
        },
        dismissButton = {
            if (!requested) TextButton(onClick = onClose) { Text("Cancel") }
        },
    )
}

@Composable
private fun PairingCode(
    model: CodeViewModel,
    retry: () -> Unit,
) {
    var pairing by remember { mutableStateOf<CodePairing?>(null) }
    var pending by remember { mutableStateOf(true) }
    var expired by remember { mutableStateOf(false) }
    LaunchedEffect(model) {
        val response = model.pairing()
        pending = false
        if (response != null) {
            val lifetime = remainingMillis(response.expiresAt)
            if (lifetime > 0) {
                pairing = response
                delay(lifetime)
                pairing = null
            }
            expired = true
        }
    }
    when {
        pending -> CircularProgressIndicator()
        expired -> Text("This code expired. Request a new one to connect.")
        pairing != null ->
            Text(
                pairing?.code.orEmpty(),
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
            )
        else -> Text("Couldn’t create a pairing code.")
    }
    if (!pending && pairing == null) TextButton(onClick = retry) { Text("Get new code") }
}

private fun remainingMillis(expiresAt: String): Long =
    try {
        Duration.between(Instant.now(), Instant.parse(expiresAt)).toMillis()
    } catch (_: DateTimeParseException) {
        0
    } catch (_: ArithmeticException) {
        0
    }
