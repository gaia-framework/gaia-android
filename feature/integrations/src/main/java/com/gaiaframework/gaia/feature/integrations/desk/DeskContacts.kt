package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.validDeskDate
import com.gaiaframework.gaia.feature.integrations.R

@Composable
internal fun ContactFields(
    input: DeskInput,
    canUpdate: Boolean,
    hasDirectory: Boolean,
    select: (Lookup) -> Unit,
    change: (DeskInput) -> Unit,
) {
    if (canUpdate) {
        OutlinedButton({ select(Lookup.RECORD) }) { Text(stringResource(R.string.desk_update_contact)) }
    }
    val hint = if (input.provider == "microsoft") R.string.desk_microsoft_contact_hint else R.string.desk_contact_hint
    Text(stringResource(hint))
    if (input.provider == "local" && hasDirectory) {
        OutlinedButton({ select(Lookup.ALIAS) }) { Text(stringResource(R.string.desk_link_address)) }
    }
    AddressFields(input, change)
    DeskField(R.string.desk_phone, input.phone) { change(input.copy(phone = it)) }
    if (input.provider == "local") {
        DeskField(R.string.desk_alias, input.alias) { change(input.copy(alias = it)) }
        DeskField(R.string.desk_relationship, input.relationship) { change(input.copy(relationship = it)) }
        DeskField(R.string.desk_important_date, input.importantDate) { change(input.copy(importantDate = it)) }
        val date = input.importantDate.orEmpty().trim()
        if (date.isNotEmpty() && !validDeskDate(date)) {
            Text(stringResource(R.string.desk_invalid_date), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun AddressFields(
    input: DeskInput,
    change: (DeskInput) -> Unit,
) {
    val selected = input.recipientSources?.singleOrNull()
    if (selected != null) {
        Text(selected.email, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.desk_link_hint))
        if (input.resourceId == null) {
            TextButton({ change(input.copy(recipientSources = null, email = null)) }) {
                Text(stringResource(R.string.desk_remove))
            }
        }
        return
    }
    DeskField(R.string.desk_email, input.email) { change(input.copy(email = it)) }
    DeskField(R.string.desk_other_emails, input.otherEmails?.joinToString(",")) { change(input.copy(otherEmails = it.split(','))) }
    val hint = if (input.provider == "microsoft") R.string.desk_more_outlook else R.string.desk_more_hint
    Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
}
