package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.ui.GaiaDialogContent

internal const val MAX_CONVERSATION_TITLE_LENGTH = 200

data class ConversationRenameState(
    val id: String,
    val title: String,
    val busy: Boolean = false,
    val error: String? = null,
)

internal fun reduceConversationNaming(
    state: ChatsUiState,
    action: ChatsAction.Naming,
): ChatReduction {
    if (state.rename?.busy == true) return ChatReduction(state)
    return when (action) {
        is ChatsAction.RequestRename ->
            ChatReduction(
                state.copy(rename = ConversationRenameState(action.conversation.id, action.conversation.title)),
            )
        is ChatsAction.RenameTitleChanged -> ChatReduction(state.copy(rename = state.rename?.copy(title = action.value, error = null)))
        ChatsAction.DismissRename -> ChatReduction(state.copy(rename = null))
        ChatsAction.ConfirmRename -> ChatReduction(state, ChatCommand.Remote.RenameConversation)
    }
}

@Composable
internal fun ConversationRenameDialog(
    state: ConversationRenameState,
    onAction: (ChatsAction) -> Unit,
) {
    val dismiss = { if (!state.busy) onAction(ChatsAction.DismissRename) }
    AlertDialog(
        onDismissRequest = dismiss,
        icon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
        title = { Text(stringResource(R.string.gaia_chats_rename_conversation)) },
        text = {
            GaiaDialogContent {
                OutlinedTextField(
                    value = state.title,
                    modifier = Modifier.fillMaxWidth(),
                    onValueChange = { onAction(ChatsAction.RenameTitleChanged(it)) },
                    label = { Text(stringResource(R.string.gaia_chats_conversation_title)) },
                    singleLine = true,
                    enabled = !state.busy,
                    isError = state.error != null,
                )
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.busy && state.title.isNotBlank() && state.title.trim().length <= MAX_CONVERSATION_TITLE_LENGTH,
                onClick = { onAction(ChatsAction.ConfirmRename) },
            ) { Text(stringResource(if (state.busy) R.string.gaia_chats_saving_title else R.string.gaia_chats_save_title)) }
        },
        dismissButton = {
            TextButton(
                enabled = !state.busy,
                onClick = dismiss,
            ) { Text(stringResource(R.string.gaia_chats_cancel_rename)) }
        },
    )
}
