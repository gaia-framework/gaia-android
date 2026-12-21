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
import com.gaiaframework.gaia.core.model.desk.downloadable
import com.gaiaframework.gaia.core.model.desk.hasValidIdentity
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
        item { ReviewField(R.string.desk_provider, account?.label ?: input.provider) }
        items(fields) { (name, value) -> ReviewField(name, value) }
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
    Text(deskKinds.label(input.kind), style = MaterialTheme.typography.titleLarge)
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

private val DeskInput.messageLabel get() = if (kind in setOf("draft", "send")) R.string.desk_body else R.string.desk_text

private fun DeskInput.fields() =
    buildList {
        providerAccountId?.let { add(R.string.desk_account_id to it) }
        add((if (kind in setOf("draft", "send")) R.string.desk_subject else R.string.desk_title) to title)
        addAll(contactFields())
        to?.forEach { add(R.string.desk_to to it) }
        cc?.forEach { add(R.string.desk_cc to it) }
        bcc?.forEach { add(R.string.desk_bcc to it) }
        addAll(resourceFields())
        addAll(recipientFields())
    }

private fun DeskInput.contactFields() =
    buildList {
        email?.let { add(R.string.desk_email to it) }
        otherEmails?.forEach { add(R.string.desk_other_emails to it) }
        relationship?.let { add(R.string.desk_relationship to it) }
        importantDate?.let { add(R.string.desk_important_date to it) }
        phone?.let { add(R.string.desk_phone to it) }
        alias?.let { add(R.string.desk_alias to it) }
    }

private fun DeskInput.documentFields() =
    buildList {
        sourceDocumentId?.let { add(R.string.desk_source_copy to it) }
        replySubject?.let { add(R.string.desk_reply_subject to it) }
        replyBody?.let { add(R.string.desk_reply_body to it) }
    }

private fun DeskInput.recipientFields() =
    recipientSources.orEmpty().map { source ->
        val values = listOfNotNull(source.email, source.provider, source.providerAccountId, source.id, source.version)
        R.string.desk_recipient_source to values.joinToString("\n")
    }

private fun DeskInput.resourceFields() =
    buildList {
        addAll(documentFields())
        attachmentId?.let { add(R.string.desk_attachment to it) }
        resourceId?.let { add(R.string.desk_resource to it) }
        version?.let { add(R.string.desk_version to it) }
        destinationId?.let { add(R.string.desk_destination to it) }
        ids?.forEach { add(R.string.desk_ids to it) }
        format?.let { add(R.string.desk_format to it) }
        action?.let { add(R.string.desk_action to it) }
        body?.let { add(messageLabel to it) }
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
private fun reviewValid(item: DeskItem): Boolean {
    val owner = LocalLifecycleOwner.current
    var valid by remember(item) { mutableStateOf(item.canApprove(Instant.now())) }
    LaunchedEffect(item, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val now = Instant.now()
            valid = item.canApprove(now)
            if (valid) {
                delay(Duration.between(now, Instant.parse(item.expiresAt)).toKotlinDuration())
                valid = false
            }
        }
    }
    return valid
}

@Composable
private fun ReviewDecisions(
    state: DeskState,
    item: DeskItem,
    model: DeskViewModel,
    account: DeskAccount?,
    accounts: List<DeskAccount>,
) {
    val valid = reviewValid(item)
    val enabled = !state.locked && !state.busy
    val blocked = state.accessIssue(item.input, account, accounts)
    if (blocked != null) Text(stringResource(blocked))
    if (!valid) Text(stringResource(R.string.desk_review_invalid), color = MaterialTheme.colorScheme.error)
    if (valid && blocked == null) {
        AcceptDeskRequest(item, model, enabled)
    }
    if (item.hasValidIdentity()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (valid) {
                OutlinedButton({ model.edit(DeskEditor(item.input)) }, enabled = enabled) {
                    Text(stringResource(R.string.desk_edit_review))
                }
            }
            TextButton({ model.decide(item, false) }, enabled = enabled) { Text(stringResource(R.string.desk_cancel)) }
        }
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
    if (item.downloadable) {
        DeskExport(item, model)
        OutlinedButton({ model.edit(DeskEditor(item.documentCopy(cloud = false))) }) {
            Text(stringResource(R.string.desk_revise_copy))
        }
        OutlinedButton({ model.edit(DeskEditor(item.documentCopy(cloud = true))) }) {
            Text(stringResource(R.string.desk_cloud_copy))
        }
        OutlinedButton({ model.edit(DeskEditor(item.attachmentDraft())) }) {
            Text(stringResource(R.string.desk_attach_draft))
        }
    }
    if (input.kind == "draft") {
        if (input.provider != "local") CheckMailboxDraft(item, model, state, account)
        OutlinedButton({ model.edit(DeskEditor(input.copy(kind = "send"))) }) { Text(stringResource(R.string.desk_send_copy)) }
        TextButton({ model.edit(DeskEditor(input)) }) { Text(stringResource(R.string.desk_copy_review)) }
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
        OutlinedButton({ model.checkDraft(item) }, enabled = !state.busy) {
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
