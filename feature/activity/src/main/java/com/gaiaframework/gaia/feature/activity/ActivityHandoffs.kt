package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.gaiaframework.gaia.core.model.activity.ActivityHandoff
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

@Composable
internal fun HandoffDialog(
    handoff: ActivityHandoff,
    state: ActivityState,
    model: ActivityViewModel,
) {
    var remaining by remember(handoff) { mutableStateOf(handoff.secondsLeft(Instant.now())) }
    LaunchedEffect(handoff) {
        while (remaining > 0) {
            delay(1000)
            remaining = handoff.secondsLeft(Instant.now())
        }
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = model::back,
        title = { Text("Continue on another device") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (remaining > 0) {
                    Text("On your other device, open Activity and choose Enter code. Use the same account and server.")
                    Text(handoff.code, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace)
                    Supporting("One use · Expires in ${remaining}s")
                } else {
                    Text("This code expired.")
                }
                if (state.issue != null) Text("Unable to verify revocation. The code will still expire automatically.")
            }
        },
        confirmButton = { TextButton(model::back, enabled = !state.busy) { Text("Close") } },
        dismissButton = {
            if (remaining > 0) TextButton(model::revoke, enabled = !state.busy) { Text("Revoke code") }
        },
    )
}

@Composable
internal fun ClaimDialog(
    dismiss: () -> Unit,
    claim: (String) -> Unit,
) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = dismiss,
        title = { Text("Continue here") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Enter the one-time code from Activity on your other device.")
                OutlinedTextField(
                    code,
                    { code = it.take(256) },
                    label = { Text("One-time code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { Button({ claim(code) }, enabled = code.isNotBlank()) { Text("Open assignment") } },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}

internal fun ActivityHandoff.secondsLeft(now: Instant): Long =
    runCatching { Duration.between(now, Instant.parse(expiresAt)).seconds.coerceIn(0, 60) }.getOrDefault(0)
