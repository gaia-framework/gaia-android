package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.domain.features.DraftStatus
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.core.model.desk.canApprove
import com.gaiaframework.gaia.core.model.desk.canDecide
import com.gaiaframework.gaia.core.model.desk.downloadable
import com.gaiaframework.gaia.feature.integrations.R
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import kotlin.time.toKotlinDuration

@Composable
internal fun DeskReview(
    state: DeskState,
    item: DeskItem,
    model: DeskViewModel,
    accounts: List<DeskAccount>,
) {
    val input = item.input
    val account = accounts.firstOrNull { it.matches(input) }
    val fields = input.fields()
    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { DeskReviewHeader(item) }
        item {
            val label = if (input.kind == "send") R.string.desk_from else R.string.desk_provider
            ReviewField(label, account?.label ?: input.provider)
        }
        items(fields) { (name, value) -> ReviewField(name, value) }
        messageLinks(input, account, model, state.actionsEnabled)
        if (item.details.isNotEmpty()) {
            item {
                HorizontalDivider()
                Text(
                    stringResource(R.string.desk_details),
                    modifier = Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        items(item.details) { detail -> DeskData(detail) }
        item { ReviewReferences(input) }
        item.result?.let { item { ReviewField(R.string.desk_result, it) } }
        item {
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (item.status) {
                    "pending" -> ReviewDecisions(state, item, model, account, accounts)
                    "completed" -> CompletedActions(item, model, state, account)
                    "dispatching", "unknown" -> Text(stringResource(R.string.desk_decision_pending))
                }
            }
        }
    }
}

@Composable
private fun DeskReviewHeader(item: DeskItem) {
    val input = item.input
    val title =
        when {
            input.kind == "send" && item.status == "pending" -> stringResource(R.string.desk_review_email)
            input.kind == "draft" && item.status == "pending" -> stringResource(R.string.desk_review_draft)
            else -> deskKinds.label(input.kind)
        }
    Text(title, style = MaterialTheme.typography.titleLarge)
    val status = if (input.kind == "send" && item.status == "completed") R.string.desk_sent else deskStatus(item.status)
    Text(stringResource(status), color = MaterialTheme.colorScheme.primary)
    Text(
        stringResource(R.string.desk_revision, item.revision) + " · " + deskTime(item.createdAt),
        style = MaterialTheme.typography.bodySmall,
    )
    if (item.status == "pending") {
        Text(stringResource(R.string.desk_expires, deskTime(item.expiresAt)), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.desk_review_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ReviewReferences(input: DeskInput) {
    val fields = remember(input) { input.references() }
    if (fields.isEmpty()) return
    var expanded by remember(input) { mutableStateOf(!input.isPreparedEmail) }
    TextButton({ expanded = !expanded }) {
        Text(stringResource(if (expanded) R.string.desk_hide_references else R.string.desk_show_references))
    }
    if (expanded) fields.forEach { (name, value) -> ReviewField(name, value) }
}

@Composable
private fun ReviewField(
    name: Int,
    value: String,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(name), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        DeskData(
            when (name) {
                R.string.desk_format -> deskFormats.label(value)
                R.string.desk_action -> deskActions.label(value)
                else -> value
            },
        )
    }
}

private val directionalControls = Regex("[\\u202a-\\u202e\\u2066-\\u2069\\u200e\\u200f]")

@Composable
private fun DeskData(value: String) {
    // Render supplied content as inert text. Escape directional overrides to avoid misleading reviews.
    val display =
        remember(value) {
            value.replace(directionalControls) {
                "[U+" +
                    it.value
                        .first()
                        .code
                        .toString(16) + "]"
            }
        }
    SelectionContainer {
        Text(display, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content))
    }
}

@Composable
private fun reviewOpen(item: DeskItem): Boolean {
    val owner = LocalLifecycleOwner.current
    var valid by remember(item) { mutableStateOf(item.canDecide(false, Instant.now())) }
    LaunchedEffect(item, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val now = Instant.now()
            valid = item.canDecide(false, now)
            if (valid) {
                delay(Duration.between(now, Instant.parse(item.expiresAt)).toKotlinDuration())
                valid = false
            }
        }
    }
    return valid
}

private val DeskState.actionsEnabled get() = !locked && !busy

@Composable
private fun ReviewDecisions(
    state: DeskState,
    item: DeskItem,
    model: DeskViewModel,
    account: DeskAccount?,
    accounts: List<DeskAccount>,
) {
    val open = reviewOpen(item)
    val valid = open && item.canApprove(Instant.now())
    val enabled = state.actionsEnabled
    val blocked = state.accessIssue(item.input, account, accounts)
    if (blocked != null) Text(stringResource(blocked))
    if (!valid) Text(stringResource(R.string.desk_review_invalid), color = MaterialTheme.colorScheme.error)
    if (valid && blocked == null) {
        AcceptDeskRequest(item, model, enabled)
    }
    if (open) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (valid) {
                OutlinedButton({ model.edit(DeskEditor(item.input)) }, enabled = enabled) {
                    Text(stringResource(R.string.desk_edit_review))
                }
                MailAlternative(item, model, accounts, enabled)
            }
            TextButton({ model.decide(item, false) }, enabled = enabled) {
                Text(stringResource(if (item.input.isPreparedEmail) R.string.desk_drop else R.string.desk_cancel))
            }
        }
    }
}

@Composable
private fun MailAlternative(
    item: DeskItem,
    model: DeskViewModel,
    accounts: List<DeskAccount>,
    enabled: Boolean,
) {
    if (!item.input.isPreparedEmail) return
    val send = item.input.kind == "send"
    val next = item.input.copy(kind = if (send) "draft" else "send")
    if (accounts.none { it.offers(next) }) return
    OutlinedButton(onClick = { model.edit(DeskEditor(next)) }, enabled = enabled) {
        Text(stringResource(if (send) R.string.desk_switch_to_draft else R.string.desk_send_copy))
    }
}

private fun DeskState.accessIssue(
    input: DeskInput,
    account: DeskAccount?,
    accounts: List<DeskAccount>,
) = when {
    account?.accepts(input) != true -> R.string.desk_need_access
    !accounts.canReadSources(input, home) -> R.string.desk_check_contacts
    else -> null
}

@Composable
private fun AcceptDeskRequest(
    item: DeskItem,
    model: DeskViewModel,
    enabled: Boolean,
) {
    var confirm by remember(item, enabled) { mutableStateOf(false) }
    val send = item.input.kind == "send"
    Button(
        onClick = { if (send) confirm = true else model.decide(item, true) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(deskVerb(item.input.kind))) }
    if (confirm && enabled) {
        ConfirmSend({ confirm = false }) {
            confirm = false
            model.decide(item, true)
        }
    }
}

@Composable
private fun CompletedActions(
    item: DeskItem,
    model: DeskViewModel,
    state: DeskState,
    account: DeskAccount?,
) {
    val input = item.input
    val enabled = state.actionsEnabled
    if (item.downloadable) {
        DeskExport(item, model, enabled)
        OutlinedButton({ model.edit(DeskEditor(item.documentCopy(cloud = false))) }, enabled = enabled) {
            Text(stringResource(R.string.desk_revise_copy))
        }
        OutlinedButton({ model.edit(DeskEditor(item.documentCopy(cloud = true))) }, enabled = enabled) {
            Text(stringResource(R.string.desk_cloud_copy))
        }
        OutlinedButton({ model.edit(DeskEditor(item.attachmentDraft())) }, enabled = enabled) {
            Text(stringResource(R.string.desk_attach_draft))
        }
    }
    if (input.kind == "draft") {
        if (input.provider != "local") CheckMailboxDraft(item, model, state, account)
        OutlinedButton({ model.edit(DeskEditor(input.copy(kind = "send"))) }, enabled = enabled) {
            Text(stringResource(R.string.desk_send_copy))
        }
        TextButton({ model.edit(DeskEditor(input)) }, enabled = enabled) { Text(stringResource(R.string.desk_copy_review)) }
    }
}

@Composable
private fun CheckMailboxDraft(
    item: DeskItem,
    model: DeskViewModel,
    state: DeskState,
    account: DeskAccount?,
) {
    Text(stringResource(R.string.desk_existing_draft), style = MaterialTheme.typography.bodySmall)
    if (account?.canReply == true && account.allows("draft")) {
        OutlinedButton({ model.checkDraft(item) }, enabled = state.actionsEnabled) {
            Text(stringResource(R.string.desk_check_draft))
        }
        state.draftStatus?.let { DraftStatusMessage(it) }
    } else {
        Text(stringResource(R.string.desk_draft_permissions))
    }
}

@Composable
private fun DraftStatusMessage(status: DraftStatus) {
    val label =
        when (status) {
            DraftStatus.UNCHANGED -> R.string.desk_draft_ok
            DraftStatus.CHANGED -> R.string.desk_draft_changed
            DraftStatus.UNAVAILABLE -> R.string.desk_draft_unavailable
        }
    val color = if (status == DraftStatus.UNCHANGED) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
    Text(stringResource(label), color = color)
}

@Composable
private fun ConfirmSend(
    dismiss: () -> Unit,
    send: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.desk_confirm_send)) },
        text = { Text(stringResource(R.string.desk_confirm_send_hint)) },
        confirmButton = { TextButton(send, Modifier.testTag("Desk.ConfirmSend")) { Text(stringResource(R.string.desk_send)) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.desk_cancel)) } },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    )
}
