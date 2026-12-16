package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.domain.features.InsightDiscussion
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightEvidence
import com.gaiaframework.gaia.core.model.insights.InsightFeedback
import java.net.URI
import java.time.Instant

@Composable
internal fun InsightDetail(
    entry: Insight,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
    discussion: InsightDiscussion,
    navigate: (String, String?) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(entry.id) { listState.scrollToItem(0) }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "${state.scopeName} · ${entry.classification.titleCase()} · ${entry.state.titleCase()}",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(entry.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        item { InsightSummary(entry, state, discussion, navigate) }
        item { InsightReason(entry) }
        deliverySection(entry, state, dispatch)
        item { InsightTimes(entry) }
        entry.investigation?.let { note ->
            item {
                SectionTitle("Background investigation")
                Text(note)
            }
        }
        item { SectionTitle("Evidence") }
        if (entry.evidence.isEmpty()) item { Text("No source is available to open.") }
        items(entry.evidence) { EvidenceCard(it, navigate) }
        item {
            if (entry.state == "active" && entry.expiresAt.instant()?.isAfter(Instant.now()) != true) {
                Text("This insight has expired. Refresh to see current updates.", color = MaterialTheme.colorScheme.error)
            }
            DelegateMeeting(entry)
            InsightControls(entry, state, dispatch)
        }
        if (entry.revisions.isNotEmpty()) item { SectionTitle("Change history") }
        items(entry.revisions) { revision ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Revision ${revision.revision} · ${revision.reason.titleCase()}", style = MaterialTheme.typography.titleSmall)
                Text(revision.at.readableTime(), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (entry.activity.isNotEmpty()) item { SectionTitle("Activity and receipts") }
        items(entry.activity) { receipt ->
            GaiaCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${receipt.action.titleCase()} · ${receipt.status.titleCase()}", style = MaterialTheme.typography.titleSmall)
                    Text(receipt.at.readableTime(), style = MaterialTheme.typography.bodySmall)
                    receipt.conversationId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,160}")) }?.let { id ->
                        TextButton({ navigate("chat/$id", null) }) { Text("Open conversation") }
                    }
                }
            }
        }
    }
}

@Composable
private fun InsightReason(entry: Insight) {
    SectionTitle("Why now?")
    Text(entry.why, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun InsightTimes(entry: Insight) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        "Checked ${entry.verifiedAt.readableTime()} · Revision ${entry.revision}",
        style = MaterialTheme.typography.bodySmall,
        color = color,
    )
    Text("Expires ${entry.expiresAt.readableTime()}", style = MaterialTheme.typography.bodySmall, color = color)
    entry.confirmedDueAt?.let { Text("Confirmed deadline ${it.readableTime()} · device time") }
    entry.snoozedUntil?.let { Text("Snoozed until ${it.readableTime()}") }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun EvidenceCard(
    evidence: InsightEvidence,
    navigate: (String, String?) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(evidence.label, style = MaterialTheme.typography.titleMedium)
            Text("${evidence.source.titleCase()} · ${evidence.observedAt.readableTime()}", style = MaterialTheme.typography.labelMedium)
            Text(evidence.excerpt)
            SourceConversation(evidence, navigate)
            evidence.url?.let { EvidenceUrl(it) }
        }
    }
}

@Composable
private fun SourceConversation(
    evidence: InsightEvidence,
    navigate: (String, String?) -> Unit,
) {
    val valid = Regex("[A-Za-z0-9_-]{1,160}")
    val conversation = evidence.conversationId?.takeIf { valid.matches(it) } ?: return
    val message = evidence.messageId
    when {
        message == null -> OutlinedButton({ navigate("chat/$conversation", null) }) { Text("Open source conversation") }
        valid.matches(message) -> OutlinedButton({ navigate(conversation, message) }) { Text("Open source message") }
    }
}

@Composable
private fun EvidenceUrl(url: String) {
    val target =
        remember(url) {
            runCatching { URI(url) }.getOrNull()?.takeIf { it.scheme == "https" && it.userInfo == null && it.host != null }
        } ?: return
    val handler = LocalUriHandler.current
    var failed by remember(url) { mutableStateOf(false) }
    TextButton({
        failed = runCatching { handler.openUri(target.toASCIIString()) }.isFailure
    }) { Text("Open source on ${target.host}") }
    if (failed) Text("Could not open this link.", color = MaterialTheme.colorScheme.error)
}

@Composable
private fun InsightControls(
    entry: Insight,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    val active = entry.state == "active" && entry.expiresAt.instant()?.isAfter(Instant.now()) == true
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (active && state.collecting && state.settings?.status?.actionsEnabled == true) {
            PreviewButtons(entry, state, dispatch)
        }
        if (active) {
            OutlinedButton({ dispatch(entry.feedback(InsightFeedback.Resolve)) }, enabled = !state.busy) { Text("Resolve") }
            FeedbackMenu(entry, !state.busy, dispatch)
        } else if (entry.state in setOf("dismissed", "snoozed", "resolved")) {
            OutlinedButton({ dispatch(entry.feedback(InsightFeedback.Undo)) }, enabled = !state.busy) { Text("Undo") }
        }
        TextButton({ dispatch(InsightsAction.Back) }) { Text("Close") }
    }
}

@Composable
private fun PreviewButtons(
    entry: Insight,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    val settings = state.settings ?: return
    var timing by remember(entry.id, entry.revision, settings.preferences.revision) { mutableStateOf(false) }
    val enabled = !state.busy
    entry.actions.forEachIndexed { index, action ->
        val timed = action == "create_reminder" && settings.status.timedReminders
        val start = { if (timed) timing = true else dispatch(InsightsAction.Preview(entry.id, entry.revision, action)) }
        val label = if (timed) "Choose reminder time" else actionLabel(action)
        if (index == 0) {
            Button(start, enabled = enabled) { Text(label) }
        } else {
            OutlinedButton(start, enabled = enabled) { Text(label) }
        }
    }
    if (timing && settings.status.timedReminders && "create_reminder" in entry.actions) {
        ReminderDialog(entry, settings.preferences, enabled, { timing = false }) {
            timing = false
            dispatch(InsightsAction.Preview(entry.id, entry.revision, "create_reminder", it))
        }
    }
}

private val actionLabels =
    mapOf(
        "investigate" to "Review investigation",
        "draft" to "Preview draft",
        "allow_checklist_refresh" to "Review automatic checklist updates",
        "revoke_checklist_refresh" to "Stop checklist updates",
        "review_checklist" to "Review checklist",
        "delegate_checklist" to "Delegate checklist",
        "create_workflow_draft" to "Preview workflow draft",
        "create_reminder" to "Preview reminder",
        "create_watcher" to "Preview watcher",
        "allow_report_refresh" to "Review automatic report updates",
        "revoke_report_refresh" to "Stop report updates",
        "review_report" to "Review report",
    )

private fun actionLabel(action: String) = actionLabels[action] ?: "Review · ${action.titleCase()}"

private fun Insight.feedback(
    action: InsightFeedback,
    hours: Long? = null,
) = InsightsAction.Respond(id, revision, action, hours)

@Composable
private fun FeedbackMenu(
    entry: Insight,
    enabled: Boolean,
    dispatch: (InsightsAction) -> Unit,
) {
    var expanded by remember(entry.id, entry.revision) { mutableStateOf(false) }
    var mute by remember(entry.id, entry.revision) { mutableStateOf(false) }

    fun respond(
        action: InsightFeedback,
        hours: Long? = null,
    ) {
        expanded = false
        dispatch(entry.feedback(action, hours))
    }
    Column {
        OutlinedButton({ expanded = true }, enabled = enabled) { Text("More options") }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem({ Text("Snooze for 1 hour") }, { respond(InsightFeedback.Snooze, 1) })
            DropdownMenuItem({ Text("Snooze for 24 hours") }, { respond(InsightFeedback.Snooze, 24) })
            DropdownMenuItem({ Text("Dismiss") }, { respond(InsightFeedback.Dismiss) })
            DropdownMenuItem({ Text("Inaccurate") }, { respond(InsightFeedback.Inaccurate) })
            DropdownMenuItem({ Text("Wrong timing") }, { respond(InsightFeedback.WrongTiming) })
            DropdownMenuItem({ Text("Show fewer like this") }, { respond(InsightFeedback.Fewer) })
            DropdownMenuItem({ Text("Stop similar insights") }, {
                expanded = false
                mute = true
            })
        }
    }
    if (mute) {
        AlertDialog(
            onDismissRequest = { mute = false },
            title = { Text("Stop similar insights?") },
            text = { Text("This changes what GAIA can suggest across your devices.") },
            confirmButton = {
                TextButton({
                    mute = false
                    respond(InsightFeedback.Mute)
                }) { Text("Stop similar insights") }
            },
            dismissButton = { TextButton({ mute = false }) { Text("Cancel") } },
        )
    }
}
