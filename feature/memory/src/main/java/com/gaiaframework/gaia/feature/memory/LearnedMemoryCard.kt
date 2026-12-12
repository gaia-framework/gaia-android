package com.gaiaframework.gaia.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.LearnedMemory
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val CORRECTION_LIMIT = 1200

@Composable
private fun LearnedActions(
    item: LearnedMemory,
    busy: Boolean,
    onAction: (MemoryAction) -> Unit,
) {
    var edit by rememberSaveable(item.id) { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = {
            onAction(MemoryAction.ChangeLearned(item.id, pinned = !item.pinned))
        }, enabled = !busy) { Text(if (item.pinned) "Unpin" else "Pin") }
        TextButton(onClick = { edit = !edit }, enabled = !busy) { Text(if (edit) "Cancel" else "Correct") }
    }
    if (edit) {
        CorrectionEditor(item, busy) { correction ->
            onAction(MemoryAction.ChangeLearned(item.id, content = correction))
            edit = false
        }
    }
    if (item.kind == "prospective" && item.state == "open") {
        TextButton(onClick = {
            onAction(MemoryAction.ChangeLearned(item.id, state = "completed"))
        }, enabled = !busy) { Text("Mark completed") }
    }
}

@Composable
private fun CorrectionEditor(
    item: LearnedMemory,
    busy: Boolean,
    onSave: (String) -> Unit,
) {
    var value by remember(item.id, item.quote) { mutableStateOf(item.quote) }
    val correction = value.trim()
    if (item.kind == "procedural" && item.state == "verified") {
        Text("You’ll need to verify this procedure again after correcting it.", style = MaterialTheme.typography.bodySmall)
    }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        isError = correction.length > CORRECTION_LIMIT,
        supportingText = { Text("${correction.length} / $CORRECTION_LIMIT") },
        label = { Text("Correction") },
        minLines = 3,
        maxLines = 6,
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy,
    )
    FilledTonalButton(
        onClick = { onSave(correction) },
        enabled = !busy && correction.length in 1..CORRECTION_LIMIT && correction != item.quote.trim(),
    ) { Text("Save correction") }
}

private fun learnedDate(timestamp: Long): String =
    DateTimeFormatter
        .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(timestamp))

private fun LearnedMemory.displayType(): String =
    when (kind) {
        "semantic" -> "Fact"
        "episodic" -> "Experience"
        "procedural" -> "Procedure"
        "user_model" -> if (state == "observed") "Choice" else "Preference"
        "prospective" -> "Commitment"
        else -> kind.replace('_', ' ').replaceFirstChar { it.titlecase() }
    }

@Composable
private fun LearnedMemorySummary(
    item: LearnedMemory,
    scope: String,
) {
    Text(
        item.displayType() + " · " + item.state.replaceFirstChar { it.titlecase() },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (item.pinned) Text("Pinned", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
    if (item.supersededAt != null) Text("Earlier version", style = MaterialTheme.typography.labelMedium)
    if (item.basis == "owner_correction") Text("Corrected by you", style = MaterialTheme.typography.labelMedium)
    Text(item.quote, style = MaterialTheme.typography.bodyLarge)
    Text(
        scope + " · " + learnedDate(item.observedAt),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (item.actionSummary.isNotBlank()) Text(item.actionSummary)
}

@Composable
internal fun LearnedMemoryCard(
    item: LearnedMemory,
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
    onOpenSource: ((String, String) -> Unit)?,
    onForget: () -> Unit,
) {
    val busy = !state.canManageLearning
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LearnedMemorySummary(item, state.scopeLabel(item.projectId))
            var details by rememberSaveable(item.id) { mutableStateOf(false) }
            TextButton(onClick = { details = !details }) { Text(if (details) "Hide details" else "Details and actions") }
            if (details) {
                HorizontalDivider()
                if (item.supersededAt == null) {
                    LearnedActions(item, busy, onAction)
                }
                MemorySources(item, onOpenSource)
                TextButton(onClick = onForget, enabled = !busy) { Text("Forget", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun MemorySources(
    item: LearnedMemory,
    open: ((String, String) -> Unit)?,
) {
    if (item.verification.isNotBlank()) {
        Text("Your verification", style = MaterialTheme.typography.labelMedium)
        Text(item.verification)
    }
    SourceButton("Open source message", item.conversationId, item.messageId, open)
    item.supportingEvidence.forEach { evidence ->
        HorizontalDivider()
        val label = evidence.role.replace('_', ' ').replaceFirstChar { it.titlecase() }
        val time = evidence.observedAt?.let { " · " + learnedDate(it) }.orEmpty()
        Text(label + time, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(evidence.quote)
        SourceButton("Open supporting message", evidence.conversationId, evidence.messageId, open)
    }
}

@Composable
private fun SourceButton(
    label: String,
    conversation: String,
    message: String,
    open: ((String, String) -> Unit)?,
) {
    if (open != null && conversation.isNotBlank() && message.isNotBlank()) {
        TextButton(onClick = { open(conversation, message) }) { Text(label) }
    }
}
