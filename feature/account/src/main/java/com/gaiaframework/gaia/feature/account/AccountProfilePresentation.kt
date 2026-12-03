package com.gaiaframework.gaia.feature.account

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.AccountProfile
import com.gaiaframework.gaia.core.model.AuthorizationSession
import com.gaiaframework.gaia.core.ui.displayTimestamp

private const val MAX_DISPLAY_NAME_LENGTH = 120

internal fun canSaveDisplayName(
    candidate: String,
    current: String?,
    busy: Boolean,
): Boolean {
    val name = candidate.trim()
    return !busy && name.length in 1..MAX_DISPLAY_NAME_LENGTH && name != current.orEmpty()
}

@Composable
internal fun ProfileNameEditor(
    profile: AccountProfile,
    busy: Boolean,
    save: (String) -> Unit,
) {
    val saved = profile.displayName.orEmpty()
    var draft by rememberSaveable(profile.id, saved) { mutableStateOf(saved) }
    val tooLong = draft.trim().length > MAX_DISPLAY_NAME_LENGTH
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            singleLine = true,
            label = { Text(stringResource(R.string.account_display_name)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            isError = tooLong,
            supportingText =
                if (tooLong) {
                    (
                        {
                            Text(
                                stringResource(R.string.account_display_name_limit, MAX_DISPLAY_NAME_LENGTH),
                            )
                        }
                    )
                } else {
                    null
                },
        )
        TextButton(onClick = { save(draft.trim()) }, enabled = canSaveDisplayName(draft, saved, busy)) {
            Text(stringResource(R.string.account_save_name))
        }
    }
}

@Composable
internal fun SessionActivity(session: AuthorizationSession) {
    session.lastUsedAt?.let { Text(stringResource(R.string.account_last_active, displayTimestamp(it))) }
    session.expiresAt?.let { Text(stringResource(R.string.account_expires, displayTimestamp(it))) }
    if (session.scopes.isEmpty()) return
    var expanded by rememberSaveable(session.id) { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(stringResource(if (expanded) R.string.account_hide_scopes else R.string.account_show_scopes))
    }
    if (expanded) Text(session.scopes.joinToString(", "), style = MaterialTheme.typography.bodySmall)
}
