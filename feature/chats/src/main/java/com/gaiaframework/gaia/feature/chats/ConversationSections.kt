package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.ConversationSummary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Number same-title chats before filtering, independently of activity and pin order. */
internal fun conversationTitleNumbers(conversations: List<ConversationSummary>): Map<String, Int> {
    val groups = conversations.distinctBy { it.id }.groupBy { it.title.trim().lowercase() }
    return buildMap {
        groups.values.filter { it.size > 1 }.forEach { group ->
            val dates = group.associate { it.id to it.createdAt.instant() }
            val ordered = group.sortedWith(compareBy<ConversationSummary> { dates[it.id] }.thenBy { it.id })
            ordered.forEachIndexed { index, chat -> put(chat.id, index + 1) }
        }
    }
}

internal fun ConversationSummary.displayTitle(number: Int?): String = if (number == null) title else "$title ($number)"

internal fun conversationGroups(
    conversations: List<ConversationSummary>,
    query: String,
    numbers: Map<String, Int> = conversationTitleNumbers(conversations),
): Pair<List<ConversationSummary>, List<ConversationSummary>> {
    val term = query.trim()
    val (pins, recent) =
        conversations
            .distinctBy { it.id }
            .filter { it.displayTitle(numbers[it.id]).contains(term, ignoreCase = true) }
            .partition { it.pinnedAt != null }
    val dates = pins.associate { it.id to it.pinnedAt.instant() }
    return pins.sortedWith(compareByDescending<ConversationSummary> { dates[it.id] }.thenBy { it.id }) to recent
}

private fun String?.instant(): Instant? = this?.let { runCatching { Instant.parse(it) }.getOrNull() }

/** Only a local, confirmed change should move the reader's focus. */
internal fun ChatsAction.Pin.newPosition(
    pins: List<ConversationSummary>,
    recent: List<ConversationSummary>,
    expanded: Boolean,
): Int? {
    val group = if (pinned) pins else recent
    val index = group.indexOfFirst { it.id == id && (it.pinRevision ?: -1) > revision }
    if (index < 0) return null
    val offset =
        when {
            pinned -> 1
            pins.isEmpty() -> 0
            expanded -> pins.size + 2
            else -> 2
        }
    return index + offset
}

@Composable
internal fun ConversationHeading(
    count: Int,
    expanded: Boolean? = null,
    onToggle: (() -> Unit)? = null,
) {
    val pinned = expanded != null
    val tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val control =
        if (onToggle == null) {
            Modifier
        } else {
            val action = stringResource(if (expanded == true) R.string.gaia_chats_collapse else R.string.gaia_chats_expand)
            val state = stringResource(if (expanded == true) R.string.gaia_chats_expanded else R.string.gaia_chats_collapsed)
            Modifier
                .clickable(onClickLabel = action, role = Role.Button, onClick = onToggle)
                .semantics { stateDescription = state }
        }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(control)
            .semantics(mergeDescendants = true) { heading() }
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (pinned) Icons.Outlined.PushPin else Icons.Outlined.History, null, Modifier.size(20.dp), tint = tint)
        Text(
            stringResource(if (pinned) R.string.gaia_chats_pinned else R.string.gaia_chats_recent),
            style = MaterialTheme.typography.titleMedium,
            color = tint,
        )
        Text(
            count.toString(),
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onToggle != null) Icon(if (expanded == true) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = tint)
    }
}

@Composable
internal fun ConversationSummary.statusLabel(pending: Boolean): String =
    listOfNotNull(
        stringResource(if (hasUnread) R.string.gaia_chats_unread else R.string.gaia_chats_read),
        stringResource(R.string.gaia_chats_pinned).takeIf { pinnedAt != null },
        stringResource(R.string.gaia_chats_saving_pin).takeIf { pending },
    ).joinToString(", ")

@Composable
internal fun ConversationMetadata(
    conversation: ConversationSummary,
    assistant: String?,
    pinning: Boolean,
) {
    val tags =
        listOfNotNull(
            stringResource(R.string.gaia_chats_fresh).takeIf { conversation.fresh == true },
            stringResource(R.string.gaia_chats_project).takeIf { conversation.projectId != null },
            (assistant ?: stringResource(R.string.gaia_chats_assistant)).takeIf { conversation.assistantId != null },
        )
    val active = conversation.lastActivityAt ?: conversation.createdAt
    val date =
        remember(active) {
            active.instant()?.atZone(ZoneId.systemDefault())?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
        }
    val detail = if (pinning) stringResource(R.string.gaia_chats_saving_pin) else (tags + conversation.model).joinToString(" · ")
    Column {
        Text(detail, maxLines = if (tags.isEmpty()) 1 else 2, overflow = TextOverflow.Ellipsis)
        if (date != null) {
            Text(
                stringResource(R.string.gaia_chats_last_active, date),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
