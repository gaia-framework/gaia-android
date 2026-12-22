package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.validDeskAddresses
import com.gaiaframework.gaia.feature.integrations.R

private fun DeskState.convertingTo(kind: String) = review?.status == "pending" && review.input.kind != kind

@Composable
internal fun DeskEdit(
    state: DeskState,
    editor: DeskEditor,
    model: DeskViewModel,
    accounts: List<DeskAccount>,
) {
    val input = editor.input
    val choices = accounts.filter { it.offers(input) }
    val account = choices.firstOrNull { it.matches(input) }
    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            if (state.convertingTo(input.kind)) {
                DeskGuidance(R.string.desk_change_kind)
            }
            DeskAccountPicker(choices, account, !state.busy) { model.edit(editor.changeAccount(it)) }
            if (account == null && input.providerAccountId != null) {
                Text(stringResource(R.string.desk_reselect_account), color = MaterialTheme.colorScheme.error)
            }
        }
        if (account != null) {
            item { DeskFields(state, editor, account, model, accounts) }
            item { ReviewChanges(state, editor, account, accounts, model::prepare) }
        }
    }
}

@Composable
private fun ReviewChanges(
    state: DeskState,
    editor: DeskEditor,
    account: DeskAccount,
    accounts: List<DeskAccount>,
    prepare: () -> Unit,
) {
    val input = editor.preparedInput(state.review)
    val validAddresses = input.validDeskAddresses()
    val recipientsAvailable = accounts.canReadSources(input, state.home)
    val authorized = recipientsAvailable && state.allowsReview(account, input) && editor.blockedMessages.isEmpty()
    if (!validAddresses) Text(stringResource(R.string.desk_invalid_address), color = MaterialTheme.colorScheme.error)
    if (!recipientsAvailable) Text(stringResource(R.string.desk_check_contacts), color = MaterialTheme.colorScheme.error)
    Text(
        stringResource(if (input.kind in setOf("compare", "summary")) R.string.desk_inspect_hint else R.string.desk_not_saved),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(onClick = prepare, enabled = authorized && validAddresses, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(deskNextAction(input.kind)))
    }
}

private fun DeskState.allowsReview(
    account: DeskAccount,
    input: DeskInput,
) = !busy && !locked && account.accepts(input) && home.resolvesAttachment(input.attachmentId)

private fun deskNextAction(kind: String) =
    when (kind) {
        "compare" -> R.string.desk_inspect_files
        "summary" -> R.string.desk_inspect_mail
        else -> R.string.desk_next
    }

private fun List<DeskAccount>.connectedDirectory() = firstOrNull { it.provider != "local" && it.canReadContacts }

@Composable
private fun DeskFields(
    state: DeskState,
    editor: DeskEditor,
    account: DeskAccount,
    model: DeskViewModel,
    accounts: List<DeskAccount>,
) {
    val input = editor.input
    val change = { next: DeskInput -> model.edit(editor.copy(input = next)) }
    val directory = accounts.connectedDirectory()
    val select = { type: Lookup ->
        val source =
            when {
                type == Lookup.ALIAS -> requireNotNull(directory)
                type == Lookup.PERSON && !account.canReadContacts -> accounts.first { it.provider == "local" }
                else -> account
            }
        model.edit(editor.copy(search = DeskLookup(type, source)))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DeskTitle(input, change)
        when (input.kind) {
            "contact" -> ContactFields(input, account.canUpdateContact, directory != null, select, change)
            "draft", "send" -> MailFields(state, account.canReply, select, change, model::addDeviceEmail)
            "summary", "organize" -> OrganizeFields(input, select, change)
            else -> FileFields(input, account, select, change)
        }
        SelectedResources(editor, change)
    }
}

@Composable
private fun DeskTitle(
    input: DeskInput,
    change: (DeskInput) -> Unit,
) {
    if (input.isReply || input.usesSourceName || input.cloudCopy) {
        if (input.title.isNotBlank()) Text(input.title, style = MaterialTheme.typography.titleMedium)
        return
    }
    val mail = input.kind in setOf("draft", "send")
    val label = if (mail) R.string.desk_subject else R.string.desk_title
    DeskField(label, input.title) { change(input.copy(title = it)) }
}

@Composable
private fun SelectedResources(
    editor: DeskEditor,
    change: (DeskInput) -> Unit,
) {
    val input = editor.input
    val ids = listOfNotNull(input.resourceId, input.destinationId) + input.ids.orEmpty()
    if (ids.isEmpty()) return
    Text(stringResource(R.string.desk_selection), style = MaterialTheme.typography.titleSmall)
    ids.forEach { id -> Text(editor.labels[id] ?: id, style = MaterialTheme.typography.bodySmall) }
    if (editor.blockedMessages.isNotEmpty()) {
        Text(stringResource(R.string.desk_choose_another), color = MaterialTheme.colorScheme.error)
    }
    TextButton({ change(input.clearSelection()) }) {
        Text(stringResource(R.string.desk_target_clear))
    }
}

@Composable
private fun MailFields(
    state: DeskState,
    canReply: Boolean,
    select: (Lookup) -> Unit,
    change: (DeskInput) -> Unit,
    addDeviceEmail: (DeskInput, String) -> Unit,
) {
    val input = requireNotNull(state.editor).input
    if (input.provider == "microsoft" && input.resourceId != null) {
        Text(stringResource(R.string.desk_outlook_reply, input.to?.singleOrNull().orEmpty()))
        DeskField(R.string.desk_body, input.body, multiline = true) { change(input.copy(body = it)) }
        DeskAttachments(state.home.items, input.attachmentId) { change(input.copy(attachmentId = it)) }
        return
    }
    Text(stringResource(R.string.desk_addresses), style = MaterialTheme.typography.bodySmall)
    MailRecipients(input, change)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ select(Lookup.PERSON) }) { Text(stringResource(R.string.desk_lookup)) }
        DeviceEmailPicker { address -> addDeviceEmail(input, address) }
    }
    DeskField(R.string.desk_cc, input.cc?.joinToString(",")) { change(input.copy(cc = it.split(','))) }
    DeskField(R.string.desk_bcc, input.bcc?.joinToString(",")) { change(input.copy(bcc = it.split(','))) }
    DeskField(R.string.desk_body, input.body, multiline = true) { change(input.copy(body = it)) }
    if (canReply) {
        if (input.provider == "microsoft") Text(stringResource(R.string.desk_outlook_reply_hint))
        OutlinedButton({ select(Lookup.REPLY) }) { Text(stringResource(R.string.desk_reply)) }
    }
    DeskAttachments(state.home.items, input.attachmentId) { change(input.copy(attachmentId = it)) }
}

@Composable
private fun MailRecipients(
    input: DeskInput,
    change: (DeskInput) -> Unit,
) {
    val sender = input.to?.firstOrNull()?.takeIf { input.isReply }
    if (sender == null) {
        DeskField(R.string.desk_to, input.to?.joinToString(",")) { change(input.copy(to = it.split(','))) }
        return
    }
    Text(stringResource(R.string.desk_gmail_reply, sender), style = MaterialTheme.typography.bodyMedium)
    val additional =
        input.to
            .orEmpty()
            .drop(1)
            .joinToString(",")
    DeskField(R.string.desk_additional_to, additional) { change(input.copy(to = listOf(sender) + it.split(','))) }
}

@Composable
private fun OrganizeFields(
    input: DeskInput,
    select: (Lookup) -> Unit,
    change: (DeskInput) -> Unit,
) {
    if (input.kind == "organize") {
        val choices = deskActions - if (input.provider == "google") setOf("move") else setOf("label", "unlabel")
        DeskOptions(choices, input.action) { change(input.copy(action = it, destinationId = null)) }
        Text(stringResource(R.string.desk_selected_mail), style = MaterialTheme.typography.bodySmall)
    }
    OutlinedButton({ select(Lookup.MESSAGES) }) { Text(stringResource(R.string.desk_find_messages)) }
    if (input.action in setOf("label", "unlabel", "move")) {
        val label = if (input.action == "move") R.string.desk_action_folder else R.string.desk_action_label
        OutlinedButton({ select(Lookup.DESTINATION) }) { Text(stringResource(label)) }
    }
}

@Composable
private fun FileFields(
    input: DeskInput,
    account: DeskAccount,
    select: (Lookup) -> Unit,
    change: (DeskInput) -> Unit,
) {
    if (input.cloudCopy) {
        ExactCopyFields(input, account, select)
        return
    }
    when (input.kind) {
        "document" -> {
            val formats = if (input.provider == "google") deskFormats else deskFormats - "googleDoc"
            DeskOptions(formats, input.format) { change(input.copy(format = it)) }
        }
        "compare" -> OutlinedButton({ select(Lookup.FILES) }) { Text(stringResource(R.string.desk_find_files)) }
        "edit", "copy", "move", "rename" -> OutlinedButton({ select(Lookup.FILE) }) { Text(stringResource(R.string.desk_choose_file)) }
    }
    if (input.kind == "edit") Text(stringResource(R.string.desk_doc_edit_hint))
    if (input.kind in setOf("edit", "document")) {
        DeskField(R.string.desk_text, input.body, multiline = true) { change(input.copy(body = it)) }
    }
    if (account.canSelectFolder(input)) FolderOption(input, account, select)
}

@Composable
private fun ExactCopyFields(
    input: DeskInput,
    account: DeskAccount,
    select: (Lookup) -> Unit,
) {
    Text(stringResource(R.string.desk_cloud_exact), style = MaterialTheme.typography.bodyMedium)
    Text(deskFormats.label(input.format ?: "text"), style = MaterialTheme.typography.titleSmall)
    Text(input.body.orEmpty(), maxLines = 6)
    if (account.canSelectFolder(input)) FolderOption(input, account, select)
}

@Composable
private fun FolderOption(
    input: DeskInput,
    account: DeskAccount,
    select: (Lookup) -> Unit,
) {
    Column {
        if (account.provider == "microsoft") Text(stringResource(R.string.desk_private_destination))
        if (!account.canCreateHere && input.destinationId == null) Text(stringResource(R.string.desk_required_folder))
        OutlinedButton({ select(Lookup.FOLDER) }) { Text(stringResource(R.string.desk_choose_folder)) }
    }
}

@Composable
private fun DeskOptions(
    options: Map<String, Int>,
    selected: String?,
    update: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, label) ->
            FilterChip(selected == id, { update(id) }, { Text(stringResource(label)) })
        }
    }
}

@Composable
internal fun DeskField(
    label: Int,
    text: String?,
    multiline: Boolean = false,
    change: (String) -> Unit,
) {
    val name = stringResource(label)
    OutlinedTextField(
        value = text.orEmpty(),
        onValueChange = change,
        singleLine = !multiline,
        minLines = if (multiline) 6 else 1,
        maxLines = if (multiline) 16 else 1,
        label = { Text(name) },
        modifier = Modifier.fillMaxWidth().testTag("Desk.$name"),
    )
}
