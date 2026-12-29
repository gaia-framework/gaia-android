package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.model.WorkUpdates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

private val ChatsUiState.workUpdatesSupported: Boolean
    get() = if (selectedConversationId == null) chatDefaults?.workUpdatesSupported == true else workUpdates != null

private val ChatsUiState.effectiveFresh: Boolean?
    get() = fresh ?: chatDefaults?.fresh.takeIf { selectedConversationId == null }

internal val ChatsUiState.canChooseWorkUpdates: Boolean
    get() = workUpdatesSupported && effectiveFresh == false && savingFreshId == null

private fun ChatsUiState.workUpdatesHint(): String =
    when {
        savingFreshId != null -> "Saving chat settings…"
        effectiveFresh == null -> "Refresh the chat to check its memory setting."
        effectiveFresh == false -> "“Only when I ask” keeps memory on. GAIA will wait for you to bring up your work."
        fresh == null -> "Your account defaults to Fresh. Select “Use memory” to allow work updates here."
        else -> "Work updates are off in Fresh chats."
    }

@Composable
private fun PolicyChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        enabled = enabled,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon =
            if (selected) {
                { Icon(Icons.Outlined.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
            } else {
                null
            },
    )
}

@Composable
internal fun ChatMemoryOptions(
    state: ChatsUiState,
    callActive: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    Text("Memory", Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge)
    if (callActive) {
        val settings = if (state.workUpdatesSupported) "memory or work updates" else "memory"
        Text("Changing $settings ends this voice call.", style = MaterialTheme.typography.bodySmall)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, value) in listOf("Use account default" to null, "Fresh chat" to true, "Use memory" to false)) {
            if (value != null || state.selectedConversationId == null) {
                PolicyChip(label, state.fresh == value, state.savingFreshId == null) { onAction(ChatsAction.FreshChanged(value)) }
            }
        }
    }
    Text(
        "Fresh keeps this chat out of recall and learning. Turning Fresh off lets GAIA recall this chat again.",
        style = MaterialTheme.typography.bodySmall,
    )
    ChatWorkOptions(state, onAction)
}

@Composable
private fun ChatWorkOptions(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    if (!state.workUpdatesSupported) return
    Text("Work updates", Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (choice in WorkUpdates.entries) {
            val label = if (choice == WorkUpdates.Inherit) "Follow my settings" else "Only when I ask"
            PolicyChip(label, (state.workUpdates ?: WorkUpdates.Inherit) == choice, state.canChooseWorkUpdates) {
                onAction(ChatsAction.WorkUpdatesChanged(choice))
            }
        }
    }
    Text(
        state.workUpdatesHint(),
        style = MaterialTheme.typography.bodySmall,
    )
}

internal fun reduceChatWork(
    state: ChatsUiState,
    value: WorkUpdates,
): ChatReduction {
    if (!state.canChooseWorkUpdates || (state.workUpdates ?: WorkUpdates.Inherit) == value) return ChatReduction(state)
    val id = state.selectedConversationId ?: return ChatReduction(state.copy(workUpdates = value))
    return ChatReduction(state.copy(savingFreshId = id), ChatCommand.Remote.SetWorkUpdates(id, value))
}

internal suspend fun MutableStateFlow<ChatsUiState>.loadChatDefaults(repository: ConversationRepository) {
    val defaults =
        runCatching { repository.chatDefaults() }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
    currentCoroutineContext().ensureActive()
    update { it.copy(chatDefaults = defaults) }
}

internal suspend fun MutableStateFlow<ChatsUiState>.saveChatPolicy(
    repository: ConversationRepository,
    command: ChatCommand.Remote.Policy,
) {
    when (command) {
        is ChatCommand.Remote.SetFresh -> updateChatFresh(repository, this, command.id, command.fresh)
        is ChatCommand.Remote.SetWorkUpdates -> updateChatWork(repository, this, command)
    }
}

private suspend fun updateChatWork(
    repository: ConversationRepository,
    state: MutableStateFlow<ChatsUiState>,
    command: ChatCommand.Remote.SetWorkUpdates,
) {
    val id = command.id
    try {
        // A lost write response is ambiguous. Verify the same conversation without retrying the write.
        runCatching { repository.updateWorkUpdates(id, command.value) }.onFailure { if (it is CancellationException) throw it }
        val saved =
            runCatching { repository.conversation(id) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
                ?.takeIf { it.id == id }
        state.update { current ->
            val selected = current.selectedConversationId == id
            current.copy(
                conversations = current.conversations.map { existing -> saved?.takeIf { it.id == existing.id } ?: existing },
                workUpdates = if (selected) saved?.workUpdates else current.workUpdates,
                fresh = if (selected) saved?.fresh else current.fresh,
                errorMessage =
                    if (selected && saved?.workUpdates != command.value) {
                        "Could not confirm work updates. Refresh this chat."
                    } else {
                        current.errorMessage
                    },
            )
        }
    } finally {
        state.update { it.copy(savingFreshId = null) }
    }
}
