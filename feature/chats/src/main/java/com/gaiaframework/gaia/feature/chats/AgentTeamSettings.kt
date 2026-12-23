package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import com.gaiaframework.gaia.core.ui.TeamDelegationSettings
import com.gaiaframework.gaia.core.ui.TeamOptions

@Composable
internal fun TeamDelegationOptions(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    key(state.selectedConversationId, state.selectedAssistantId, state.selectedProjectId) {
        TeamDelegationSettings(
            TeamOptions(
                state.teamPresets,
                state.assistants,
                state.delegationEnabled ?: (state.assistantDelegationEnabled == true),
                state.effectiveTeam,
                !state.isSending && !state.delegationSaving,
                state.selectedProjectId,
                models = state.imageCatalog.chatModels,
                requestModels = { onAction(ChatsAction.RetryImageDiscovery) },
            ),
            onChange = { onAction(ChatsAction.TeamPresets(it)) },
            onSelect = { enabled, team -> onAction(ChatsAction.DelegationChanged(enabled, team)) },
        )
    }
}

@Composable
internal fun TeamField(
    value: String,
    label: String,
    onValue: (String) -> Unit,
) {
    OutlinedTextField(value, onValue, Modifier.fillMaxWidth(), label = { Text(label) })
}
