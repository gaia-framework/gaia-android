package com.gaiaframework.gaia.feature.memory.identity

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.IdentityEdit
import com.gaiaframework.gaia.core.model.IdentityEntry
import com.gaiaframework.gaia.core.model.IdentityKind

@Composable
internal fun IdentityDetail(
    entry: IdentityEntry,
    state: IdentityUiState,
    model: IdentityViewModel,
    openChat: (String, String) -> Unit,
) {
    var editing by remember(entry) { mutableStateOf(false) }
    var text by remember(entry) { mutableStateOf(entry.content) }
    var confirmation by remember(entry) { mutableStateOf<EntryAction?>(null) }
    if (confirmation != null) {
        EntryConfirmation(entry, state, model, confirmation == EntryAction.SHARE) { confirmation = null }
        return
    }
    BackHandler { if (editing) editing = false else model.previousDetail() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = model::previousDetail, enabled = !state.busy) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
            Text("Back", Modifier.padding(start = 6.dp))
        }
        Text(entry.kind.label(), modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text(
            state.destinationName(entry.projectId) + " · " + authorLabel(entry.author) + " · Recorded " + identityDate(entry.recordedAt),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (editing) {
            OutlinedTextField(text, { text = it }, label = { Text("Correction") })
            EntrySaveButton(text, entry, state, model)
            TextButton(onClick = { editing = false }) { Text("Cancel") }
        } else {
            Text(entry.content, style = MaterialTheme.typography.titleMedium)
            EntryActions(entry, state, model) { action ->
                if (action == EntryAction.CORRECT) editing = true else confirmation = action
            }
        }
        EntryEvidence(entry, state, model, openChat)
    }
}

@Composable
private fun EntrySaveButton(
    text: String,
    entry: IdentityEntry,
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    TextButton(
        onClick = { model.change(entry, IdentityEdit(entry.revision, content = text.trim())) },
        enabled = !state.busy && text.isNotBlank() && text.length <= 800,
    ) { Text("Save correction") }
}

private enum class EntryAction { SHARE, CORRECT, FORGET }

@Composable
private fun EntryActions(
    entry: IdentityEntry,
    state: IdentityUiState,
    model: IdentityViewModel,
    onAction: (EntryAction) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.assistantId != null && entry.kind == IdentityKind.LESSON && !entry.retired) {
            TextButton(onClick = { onAction(EntryAction.SHARE) }, enabled = !state.busy) { Text("Share with GAIA") }
        }
        TextButton(onClick = { onAction(EntryAction.CORRECT) }, enabled = !state.busy) { Text("Correct") }
        TextButton(
            onClick = { model.change(entry, IdentityEdit(entry.revision, pinned = !entry.pinned)) },
            enabled = !state.busy,
        ) { Text(if (entry.pinned) "Unpin" else "Pin") }
        TextButton(
            onClick = { model.change(entry, IdentityEdit(entry.revision, retired = !entry.retired)) },
            enabled = !state.busy,
        ) { Text(if (entry.retired) "Restore" else "Retire") }
        TextButton(onClick = { onAction(EntryAction.FORGET) }, enabled = !state.busy) {
            Text("Forget", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun EntryConfirmation(
    entry: IdentityEntry,
    state: IdentityUiState,
    model: IdentityViewModel,
    sharing: Boolean,
    dismiss: () -> Unit,
) {
    if (sharing) {
        val destination = state.destinationName(entry.projectId)
        IdentityConfirmation("Share lesson with GAIA?", "Destination: $destination\n\n${entry.content}", dismiss, "Share lesson") {
            model.share(entry)
            dismiss()
        }
    } else {
        IdentityRemovalDialog(entry, state, model, dismiss) {
            model.forget(entry)
            dismiss()
        }
    }
}

@Composable
internal fun IdentityConfirmation(
    title: String,
    message: String,
    dismiss: () -> Unit,
    action: String = "Reset journal",
    confirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = confirm) { Text(action) } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
