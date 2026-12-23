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
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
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
    var expanded by rememberSaveable { mutableStateOf(true) }
    val numbers = remember(state.conversations) { conversationTitleNumbers(state.conversations) }
    val groups = remember(state.conversations, query) { conversationGroups(state.conversations, query, numbers) }
    val sections = Sections(groups.first, groups.second, query.isNotBlank(), expanded)
    val grid = rememberLazyGridState()
    val movement = remember(query) { PinMovement() }
    val names = remember(state.assistants) { state.assistants.associate { it.id to it.name } }
    movement.FollowChange(state, grid, sections) { expanded = true }
    val row: @Composable (ConversationSummary) -> Unit = { conversation ->
        val selected = !state.showConversationList && state.selectedConversationId == conversation.id
        val detail = RowDetail(selected, conversation.id in state.pinning, names[conversation.assistantId], numbers[conversation.id])
        ConversationRow(conversation, detail, movement.anchor(conversation.id)) { action ->
            if (action is ChatsAction.Pin) movement.request = action
            if (action is ChatsAction.SelectConversation) focus.clearFocus()
            onAction(action)
        }
    }
    LazyVerticalGrid(
        state = grid,
        columns = GridCells.Adaptive(360.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    ) {
        conversationNotices(state, sections.noMatches, onAction)
        sections.render(this, row) { expanded = !expanded }
    }
}

private data class Sections(
    val pinned: List<ConversationSummary>,
    val recent: List<ConversationSummary>,
    val searching: Boolean,
    val expanded: Boolean,
) {
    val noMatches get() = searching && pinned.isEmpty() && recent.isEmpty()
    val showPins get() = expanded || searching

    fun render(
        scope: LazyGridScope,
        row: @Composable (ConversationSummary) -> Unit,
        toggle: () -> Unit,
    ) = with(scope) {
        if (pinned.isNotEmpty()) {
            item(key = "pinned-heading", span = { GridItemSpan(maxLineSpan) }) {
                ConversationHeading(pinned.size, showPins, toggle.takeUnless { searching })
            }
            if (showPins) items(pinned, key = ConversationSummary::id) { row(it) }
            if (recent.isNotEmpty()) {
                item(key = "recent-heading", span = { GridItemSpan(maxLineSpan) }) { ConversationHeading(recent.size) }
            }
        }
        items(recent, key = ConversationSummary::id) { row(it) }
    }
}

private class PinMovement {
    private val moved = FocusRequester()
    var request by mutableStateOf<ChatsAction.Pin?>(null)

    fun anchor(id: String): Modifier = if (request?.id == id) Modifier.focusRequester(moved) else Modifier

    @Composable
    fun FollowChange(
        state: ChatsUiState,
        grid: LazyGridState,
        sections: Sections,
        expand: () -> Unit,
    ) {
        LaunchedEffect(request, state.pinning, state.conversationListError, sections) {
            val target = request ?: return@LaunchedEffect
            if (target.id in state.pinning) return@LaunchedEffect
            if (state.conversationListError != null) {
                request = null
                return@LaunchedEffect
            }
            val index = target.newPosition(sections.pinned, sections.recent, sections.showPins) ?: return@LaunchedEffect
            if (target.pinned && !sections.showPins) {
                expand()
                return@LaunchedEffect
            }
            grid.scrollToItem((index - 1).coerceAtLeast(0))
            if (grid.layoutInfo.visibleItemsInfo.any { it.key == target.id }) moved.requestFocus()
            request = null
        }
    }
}

private fun LazyGridScope.conversationNotices(
    state: ChatsUiState,
    noMatches: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    state.conversationListError?.let { message ->
        item(key = "list-error", span = { GridItemSpan(maxLineSpan) }) { ConversationListError(message, state.isLoading, onAction) }
    }
    if (!state.isLoading && state.conversationListError == null && state.conversations.isEmpty()) {
        item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { EmptyConversations(onAction) }
    }
    if (noMatches) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(R.string.gaia_chats_no_search_matches), Modifier.padding(16.dp))
        }
    }
}

private data class RowDetail(
    val isSelected: Boolean,
    val pinning: Boolean,
    val assistant: String?,
    val number: Int?,
)

@Composable
private fun ConversationRow(
    conversation: ConversationSummary,
    detail: RowDetail,
    anchor: Modifier,
    onAction: (ChatsAction) -> Unit,
) {
    val (isSelected, pinning, assistant) = detail
    val pinned = conversation.pinnedAt != null
    val status = conversation.statusLabel(pinning)
    val open = stringResource(R.string.gaia_chats_open)
    val options = stringResource(R.string.gaia_chats_show_options)
    var menuExpanded by remember(conversation.id) { mutableStateOf(false) }

    GaiaCard(
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (pinned) {
                        MaterialTheme.colorScheme.primaryContainer.copy(
                            alpha = 0.38f,
                        )
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
            ),
        modifier =
            anchor
                .fillMaxWidth()
                .semantics {
                    selected = isSelected
                    stateDescription = status
                }.combinedClickable(
                    onClickLabel = open,
                    onClick = { if (!isSelected) onAction(ChatsAction.SelectConversation(conversation.id)) },
                    onLongClickLabel = options,
                    onLongClick = { menuExpanded = true },
                ),
    ) {
        ListItem(
            colors =
                ListItemDefaults.colors(
                    containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                ),
            leadingContent = { GaiaIconTile(if (pinned) Icons.Outlined.PushPin else Icons.Outlined.ChatBubbleOutline) },
            headlineContent = { ConversationTitle(conversation, detail.number) },
            supportingContent = { ConversationMetadata(conversation, assistant, pinning) },
            trailingContent = {
                Box {
                    GaiaIconButton(
                        stringResource(R.string.gaia_chats_conversation_options),
                        Icons.Outlined.MoreVert,
                        { menuExpanded = true },
                    )
                    ConversationMenu(conversation, menuExpanded, pinning, onAction) { menuExpanded = false }
                }
            },
        )
    }
}

@Composable
private fun ConversationMenu(
    conversation: ConversationSummary,
    expanded: Boolean,
    pinning: Boolean,
    onAction: (ChatsAction) -> Unit,
    dismiss: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = dismiss) {
        InspectConversationMenuItem(conversation.id, dismiss)
        PinAction(conversation, pinning, onAction, dismiss)
        DropdownMenuItem(
            text = { Text(stringResource(R.string.gaia_chats_rename_conversation)) },
            onClick = {
                dismiss()
                onAction(ChatsAction.RequestRename(conversation))
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.gaia_chats_delete_conversation_2)) },
            leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
            onClick = {
                dismiss()
                onAction(ChatsAction.RequestDelete(conversation))
            },
        )
    }
}

@Composable
private fun ConversationTitle(
    conversation: ConversationSummary,
    number: Int?,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (conversation.hasUnread) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Text(
            conversation.displayTitle(number),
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
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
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

@Composable
private fun PinAction(
    conversation: ConversationSummary,
    pinning: Boolean,
    onAction: (ChatsAction) -> Unit,
    dismiss: () -> Unit,
) {
    conversation.pinRevision?.let { revision ->
        val pinned = conversation.pinnedAt != null
        DropdownMenuItem(
            text = { Text(stringResource(if (pinned) R.string.gaia_chats_unpin else R.string.gaia_chats_pin)) },
            enabled = !pinning,
            leadingIcon = { Icon(Icons.Outlined.PushPin, null) },
            onClick = {
                dismiss()
                onAction(ChatsAction.Pin(conversation.id, revision, !pinned))
            },
        )
    }
}
