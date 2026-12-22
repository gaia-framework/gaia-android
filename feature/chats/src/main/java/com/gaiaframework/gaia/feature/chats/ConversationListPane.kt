package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.designsystem.GaiaIconTile
import com.gaiaframework.gaia.core.designsystem.GaiaMark
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
fun ConversationListPane(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            GaiaHeading(stringResource(R.string.gaia_chats_chats), modifier = Modifier.weight(1f))
            Button(onClick = {
                focus.clearFocus()
                onAction(ChatsAction.NewChat)
            }) { Text(stringResource(R.string.gaia_chats_new_chat)) }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.gaia_chats_search_conversations)) },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    GaiaIconButton(
                        stringResource(R.string.gaia_chats_clear_search),
                        Icons.Outlined.Close,
                        { query = "" },
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        )
        PullToRefreshBox(
            isRefreshing = state.isLoading,
            onRefresh = { onAction(ChatsAction.RefreshConversations) },
            modifier = Modifier.weight(1f),
        ) {
            ConversationRows(state, query, onAction)
        }
    }
    state.rename?.let { ConversationRenameDialog(it, onAction) }
}

@Composable
private fun ConversationRows(
    state: ChatsUiState,
    query: String,
    onAction: (ChatsAction) -> Unit,
) {
    val focus = LocalFocusManager.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(360.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    ) {
        state.conversationListError?.let { message ->
            item(key = "list-error", span = { GridItemSpan(maxLineSpan) }) { ConversationListError(message, state.isLoading, onAction) }
        }
        if (!state.isLoading && state.conversationListError == null && state.conversations.isEmpty()) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { EmptyConversations(onAction) }
        }
        val matching = matchingConversations(state.conversations, query)
        if (query.isNotBlank() && matching.isEmpty()) {
            item(
                span = { GridItemSpan(maxLineSpan) },
            ) { Text(stringResource(R.string.gaia_chats_no_search_matches), Modifier.padding(16.dp)) }
        }
        items(matching, key = ConversationSummary::id) { conversation ->
            ConversationRow(conversation, !state.showConversationList && state.selectedConversationId == conversation.id) { action ->
                if (action is ChatsAction.SelectConversation) focus.clearFocus()
                onAction(action)
            }
        }
    }
}

private fun matchingConversations(
    conversations: List<ConversationSummary>,
    query: String,
): List<ConversationSummary> = conversations.filter { it.title.contains(query.trim(), ignoreCase = true) }

@Composable
private fun ConversationRow(
    conversation: ConversationSummary,
    isSelected: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    var menuExpanded by remember(conversation.id) { mutableStateOf(false) }

    GaiaCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics {
                    selected = isSelected
                    stateDescription = if (conversation.hasUnread) "Unread" else "Read"
                }.combinedClickable(
                    onClickLabel = "Open conversation",
                    onClick = { if (!isSelected) onAction(ChatsAction.SelectConversation(conversation.id)) },
                    onLongClickLabel = "Show conversation options",
                    onLongClick = { menuExpanded = true },
                ),
    ) {
        ListItem(
            colors =
                ListItemDefaults.colors(
                    containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                ),
            leadingContent = { GaiaIconTile(Icons.Outlined.ChatBubbleOutline) },
            headlineContent = {
                ConversationTitle(conversation)
            },
            supportingContent = { Text(conversation.model, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingContent = {
                Box {
                    GaiaIconButton(
                        stringResource(R.string.gaia_chats_conversation_options),
                        Icons.Outlined.MoreVert,
                        { menuExpanded = true },
                    )
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        InspectConversationMenuItem(conversation.id) { menuExpanded = false }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.gaia_chats_rename_conversation)) },
                            onClick = {
                                menuExpanded = false
                                onAction(ChatsAction.RequestRename(conversation))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.gaia_chats_delete_conversation_2)) },
                            leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onAction(ChatsAction.RequestDelete(conversation))
                            },
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun ConversationTitle(conversation: ConversationSummary) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (conversation.hasUnread) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Text(
            conversation.title,
            fontWeight = if (conversation.hasUnread) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ConversationListError(
    message: String,
    loading: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    ) {
        Text(message, color = MaterialTheme.colorScheme.error)
        Button(
            onClick = { onAction(ChatsAction.RefreshConversations) },
            enabled = !loading,
        ) { Text(stringResource(R.string.gaia_chats_try_again)) }
    }
}

@Composable
private fun EmptyConversations(onAction: (ChatsAction) -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    ) {
        GaiaMark(Modifier.size(56.dp))
        Text(stringResource(R.string.gaia_chats_start_a_conversation), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.gaia_chats_empty_description),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = { onAction(ChatsAction.NewChat) }) { Text(stringResource(R.string.gaia_chats_new_chat)) }
    }
}
