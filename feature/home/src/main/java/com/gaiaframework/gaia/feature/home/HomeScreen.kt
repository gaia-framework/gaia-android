@file:Suppress("FunctionNaming")

package com.gaiaframework.gaia.feature.home

import android.text.format.DateUtils
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.designsystem.GaiaIconTile
import com.gaiaframework.gaia.core.designsystem.GaiaMark
import com.gaiaframework.gaia.core.model.ConversationSummary
import java.time.Instant

@Composable
fun HomeScreen(
    onShortcut: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
    activityCaption: String? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeContent(state, onShortcut, modifier, viewModel::refresh, activityCaption)
}

@Composable
fun HomeContent(
    state: HomeUiState,
    onShortcut: (String) -> Unit,
    modifier: Modifier = Modifier,
    onRefresh: () -> Unit = {},
    activityCaption: String? = null,
) {
    val shortcuts =
        listOf(
            HomeShortcut("chat/new", "New chat", Icons.Outlined.AddComment),
            HomeShortcut("chat/camera", "Camera chat", Icons.Outlined.CameraAlt),
            HomeShortcut("voice/call", "Voice", Icons.Outlined.RecordVoiceOver),
            HomeShortcut("voice/translate", "Translation", Icons.Outlined.Translate),
            HomeShortcut("create", "Create", Icons.Outlined.CreateNewFolder),
            HomeShortcut("tasks", "Tasks", Icons.Outlined.EventAvailable),
            HomeShortcut("notifications", "Notifications", Icons.Outlined.Notifications),
            HomeShortcut("status", "System status", Icons.Outlined.Info),
        )
    LazyVerticalGrid(
        columns = GridCells.Adaptive(132.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            HomeWelcome(state, onRefresh)
        }
        if (activityCaption != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ShortcutCard(HomeShortcut("activity", activityCaption, Icons.Outlined.Checklist)) { onShortcut("activity") }
            }
        }
        items(shortcuts, key = HomeShortcut::route) { shortcut ->
            ShortcutCard(shortcut) { onShortcut(shortcut.route) }
        }
        if (state.recent.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { RecentConversationsHeading(onShortcut) }
            items(state.recent, key = { "recent-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { conversation ->
                RecentConversationRow(conversation, onShortcut)
            }
        }
    }
}

@Composable
private fun RecentConversationsHeading(onShortcut: (String) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        Text(
            stringResource(R.string.gaia_home_recent_conversations),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onShortcut("chats") }) {
            Text(stringResource(R.string.gaia_home_see_all))
        }
    }
}

@Composable
private fun RecentConversationRow(
    conversation: ConversationSummary,
    onShortcut: (String) -> Unit,
) {
    val readState = stringResource(if (conversation.hasUnread) R.string.gaia_home_unread else R.string.gaia_home_read)
    GaiaCard(
        onClick = { onShortcut("chat/${conversation.id}") },
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = readState },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                Text(
                    conversation.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (conversation.hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                ConversationTimestamp(conversation.lastActivityAt)
            }
            if (conversation.hasUnread) {
                Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
        }
    }
}

@Composable
private fun ConversationTimestamp(timestamp: String?) {
    val instant = timestamp?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return
    Text(
        DateUtils.getRelativeTimeSpanString(instant, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun HomeWelcome(
    state: HomeUiState,
    onRefresh: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GaiaMark(Modifier.size(46.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.gaia_home_gaia), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val tint = if (state.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    Box(Modifier.size(7.dp).background(tint, CircleShape))
                    Text(
                        if (state.connected) "Live updates connected" else "Live updates reconnecting",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onRefresh, enabled = !state.loading) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh home")
            }
        }
        GaiaHeading(stringResource(R.string.gaia_home_good_to_see_you))
        Text(
            stringResource(R.string.gaia_home_what_would_you_like_to_do),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.unreadCount > 0) {
            Text(
                stringResource(R.string.gaia_home_value_unread_notifications, state.unreadCount),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun ShortcutCard(
    shortcut: HomeShortcut,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val primaryAction = shortcut.route == "chat/new"
    val background = if (primaryAction) scheme.primary else scheme.surfaceContainerLow
    val tint =
        when {
            primaryAction -> scheme.onPrimary
            shortcut.route.startsWith("voice/") -> scheme.secondary
            else -> scheme.primary
        }
    GaiaCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = background),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GaiaIconTile(shortcut.icon, tint = tint)
            Text(shortcut.label, style = MaterialTheme.typography.titleSmall)
        }
    }
}
