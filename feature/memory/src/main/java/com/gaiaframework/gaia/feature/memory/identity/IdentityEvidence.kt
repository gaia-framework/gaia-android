package com.gaiaframework.gaia.feature.memory.identity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.IdentityEntry
import com.gaiaframework.gaia.core.model.IdentityReceipt
import com.gaiaframework.gaia.core.model.RelatedIdentityEntry

@Composable
internal fun EntryEvidence(
    entry: IdentityEntry,
    state: IdentityUiState,
    model: IdentityViewModel,
    openChat: (String, String) -> Unit,
) {
    EvidenceGroup("Supporting experience") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Experienced " + identityDate(entry.occurredAt),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(entry.evidence, style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = { openChat(entry.conversationId, entry.messageId) }) { Text("Open source message") }
        }
    }
    state.supporting?.let { records ->
        RelatedEntries(records.related, state.busy) { model.inspect(it, related = true) }
        ReceiptList(records.actions)
    }
    if (state.revisions.isNotEmpty()) EntryHistory(state.revisions, entry.revision)
    if (state.error) {
        Text("The entry may have changed. Return to the journal and refresh before trying again.")
        OutlinedButton(onClick = model::closeDetail, enabled = !state.busy) { Text("Return to journal") }
    }
}

@Composable
private fun EvidenceGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        OutlinedCard(Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
private fun RelatedEntries(
    entries: List<RelatedIdentityEntry>,
    busy: Boolean,
    open: (String) -> Unit,
) {
    if (entries.isEmpty()) return
    EvidenceGroup("Related entries") {
        entries.forEachIndexed { index, related ->
            if (index > 0) EvidenceDivider()
            Surface(
                onClick = { open(related.entry.id) },
                enabled = !busy,
                modifier =
                    Modifier.fillMaxWidth().semantics { role = Role.Button }.testTag(
                        "identity-related-" + related.entry.id,
                    ),
                color = Color.Transparent,
            ) {
                ListItem(
                    headlineContent = { Text(related.entry.content, style = MaterialTheme.typography.bodyMedium) },
                    overlineContent = { Text(relationLabel(related.relation) + " · " + related.entry.kind.label()) },
                    trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun ReceiptList(actions: List<IdentityReceipt>) {
    if (actions.isEmpty()) return
    EvidenceGroup("Action receipts") {
        actions.forEachIndexed { index, receipt ->
            if (index > 0) EvidenceDivider()
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(receiptLabel(receipt.functionName), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(
                    receipt.status.displayWords(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EntryHistory(
    entries: List<IdentityEntry>,
    current: Long,
) {
    EvidenceGroup("Revision history") {
        entries.forEachIndexed { index, version ->
            if (index > 0) EvidenceDivider()
            Column(
                Modifier.fillMaxWidth().padding(16.dp).testTag("identity-version-" + version.revision),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "Version " + version.revision +
                        if (version.revision ==
                            current
                        ) {
                            " · Current"
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    authorLabel(version.author) + " · " + identityDate(version.recordedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(version.content, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun EvidenceDivider() {
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

internal fun authorLabel(author: String): String =
    when (author) {
        "owner" -> "Owner edit"
        "shared" -> "Shared lesson"
        else -> "Identity"
    }

private fun relationLabel(value: String): String =
    when (value) {
        "derived_from" -> "Based on this entry"
        "same_experience" -> "From the same experience"
        "contradicts" -> "Conflicts with this entry"
        "supersedes" -> "Replaces this entry"
        "supports" -> "Supports this entry"
        else -> value.displayWords()
    }

private fun receiptLabel(value: String): String =
    when (value) {
        "get_adaptive_identity" -> "Read the identity profile"
        "get_self_memory" -> "Read a journal entry"
        "propose_self_memory" -> "Propose a journal entry"
        "search_self_memories" -> "Search the identity journal"
        else -> value.displayWords()
    }

private fun String.displayWords(): String = replace('_', ' ').replaceFirstChar(Char::uppercase)
