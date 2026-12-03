package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.domain.chat.PendingSubagentOperation

@Composable
internal fun SubagentUnconfirmedInstruction(
    pending: PendingSubagentOperation,
    busy: Boolean,
    retry: () -> Unit,
) {
    Text("An earlier instruction is awaiting confirmation.", style = MaterialTheme.typography.labelMedium)
    pending.name?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
    var expanded by remember(pending) { mutableStateOf(false) }
    TextButton(
        onClick = { expanded = !expanded },
    ) { Text(if (expanded) "Hide unconfirmed instruction" else "Show unconfirmed instruction") }
    if (expanded) SelectionContainer { Text(pending.text) }
    Button(onClick = retry, enabled = !busy) { Text("Retry unconfirmed instruction") }
}
