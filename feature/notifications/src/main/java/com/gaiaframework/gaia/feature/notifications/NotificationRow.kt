package com.gaiaframework.gaia.feature.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.GaiaMarkdown
import com.gaiaframework.gaia.core.ui.MarkdownPreviewText

@Composable
fun NotificationRow(
    notification: NotificationItem,
    state: NotificationRowState,
    onSelected: () -> Unit,
    onOpen: () -> Unit,
    onRead: () -> Unit,
) {
    GaiaCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .semantics {
                    stateDescription = if (notification.read) "Read" else "Unread"
                }.combinedClickable(
                    enabled = state.enabled,
                    onClick = if (state.selecting) onSelected else onOpen,
                    onLongClickLabel = stringResource(R.string.gaia_notifications_select),
                    onLongClick = onSelected,
                ),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.selecting) {
                Checkbox(
                    checked = state.selected,
                    enabled = state.enabled,
                    onCheckedChange = { onSelected() },
                    modifier = Modifier.semantics { contentDescription = "Select ${notification.title}" },
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { NotificationTitle(notification) }
                    if (!state.selecting) NotificationMenu(notification, state.enabled, onSelected, onRead)
                }
                NotificationBody(notification, state, onSelected)
            }
        }
    }
}

@Composable
private fun NotificationTitle(notification: NotificationItem) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!notification.read) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Text(
            notification.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (notification.read) FontWeight.Normal else FontWeight.SemiBold,
        )
    }
}

@Composable
private fun NotificationBody(
    notification: NotificationItem,
    state: NotificationRowState,
    onSelected: () -> Unit,
) {
    var expanded by rememberSaveable(notification.id) { mutableStateOf(false) }
    var overflowing by remember(notification.id) { mutableStateOf(false) }
    val onOpenLink: ((String) -> Unit)? =
        when {
            !state.enabled -> ({ _ -> })
            state.selecting -> ({ _ -> onSelected() })
            else -> null
        }
    NotificationPreview(notification, expanded, onOpenLink) { overflowing = it }
    if (overflowing || expanded) {
        TextButton(enabled = state.enabled, onClick = { if (state.selecting) onSelected() else expanded = !expanded }) {
            Text(stringResource(if (expanded) R.string.gaia_notifications_show_less else R.string.gaia_notifications_show_more))
        }
    }
}

@Composable
private fun NotificationMenu(
    notification: NotificationItem,
    enabled: Boolean,
    onSelected: () -> Unit,
    onRead: () -> Unit,
) {
    var menuOpen by remember(notification.id) { mutableStateOf(false) }
    val readLabel = if (notification.read) R.string.gaia_notifications_mark_unread else R.string.gaia_notifications_mark_read
    Box {
        GaiaIconButton(stringResource(R.string.gaia_notifications_options), Icons.Outlined.MoreVert, { menuOpen = true }, enabled = enabled)
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(text = { Text(stringResource(readLabel)) }, enabled = enabled, onClick = {
                menuOpen = false
                onRead()
            })
            DropdownMenuItem(
                text = { Text(stringResource(R.string.gaia_notifications_select)) },
                enabled = enabled,
                onClick = {
                    menuOpen = false
                    onSelected()
                },
            )
        }
    }
}

@Composable
private fun NotificationPreview(
    notification: NotificationItem,
    expanded: Boolean,
    onOpenLink: ((String) -> Unit)?,
    onOverflow: (Boolean) -> Unit,
) {
    val content = notification.body ?: notification.preview
    if (expanded) {
        GaiaMarkdown(content, onOpenLink = onOpenLink)
    } else {
        MarkdownPreviewText(content, onOverflow)
    }
    if (notification.priority != "normal") {
        Text(
            notification.priority.replaceFirstChar(Char::uppercase),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
