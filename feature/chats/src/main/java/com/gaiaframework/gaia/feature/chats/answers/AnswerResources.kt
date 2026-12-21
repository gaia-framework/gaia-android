package com.gaiaframework.gaia.feature.chats.answers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.model.WorkflowStatusFilter
import com.gaiaframework.gaia.core.model.scheduledTaskTime
import com.gaiaframework.gaia.core.ui.ChatAudioAttachment
import com.gaiaframework.gaia.core.ui.ChatVideoAttachment
import com.gaiaframework.gaia.core.ui.SavedImageCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private data class Resource(
    val title: String,
    val status: String,
    val chat: String? = null,
    val media: MediaItem? = null,
)

private data class Page(
    val items: List<Resource>,
    val next: String? = null,
    val partial: Boolean = false,
)

private fun MediaItem.playable(kind: String): Boolean {
    val valid = status == "ready" && id.isNotBlank() && type in setOf("image", "video", "audio")
    return valid && mimeType?.startsWith(type + "/") == true && (kind != "image" || type == "image")
}

private suspend fun AnswerAccount.page(
    kind: String,
    cursor: String?,
): Page =
    when (kind) {
        "tasks" ->
            Page(
                tasks.tasks().map {
                    Resource(it.text, it.status + " · " + scheduledTaskTime(it.nextTriggerAt, it.timezone))
                },
            )
        "devices" -> Page(devices.devices().map { Resource(it.name, listOfNotNull(it.status, it.platform).joinToString(" · ")) })
        "approvals" ->
            repository.approvals(cursor).let {
                Page(it.items.map { review -> Resource(review.title, "Pending", review.conversationId) }, it.nextCursor, it.partial)
            }
        "workflows" ->
            {
                val page = workflows.list(null, cursor, WorkflowStatusFilter.All)
                Page(page.records.map { Resource(it.name, it.status) }, page.nextCursor)
            }
        "image", "media" ->
            media.mediaPage(type = "image".takeIf { kind == "image" }, cursor = cursor).let { page ->
                val playable = page.items.filter { it.playable(kind) }
                Page(playable.map { Resource(it.name, it.type, media = it) }, page.nextCursor)
            }
        else -> error("Unsupported resource")
    }

@Composable
internal fun Resources(
    kind: String,
    account: AnswerAccount?,
) {
    var open by remember { mutableStateOf(false) }
    val media = kind == "media" || kind == "image"
    val name =
        when (kind) {
            "image" -> "images"
            "approvals" -> "pending chat approvals"
            else -> kind
        }
    OutlinedButton({ open = !open }, enabled = account != null) {
        Text(if (open) "Hide $name" else "View my $name")
    }
    if (open && account != null) key(account, kind) { OpenResources(kind, account, media) }
}

private fun canRefresh(
    cursor: String?,
    offset: Int,
    failed: Boolean,
    media: Boolean,
) = cursor == null && offset == 0 && !failed && !media

@Composable
private fun OpenResources(
    kind: String,
    account: AnswerAccount,
    media: Boolean,
) {
    val owner = LocalLifecycleOwner.current
    var page by remember { mutableStateOf<Page?>(null) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var offset by remember(cursor) { mutableStateOf(0) }
    LaunchedEffect(owner, cursor, refresh) {
        failed = false
        page = null
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                try {
                    page = account.page(kind, cursor)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                }
                if (!canRefresh(cursor, offset, failed, media)) break
                delay(60000L)
            } while (offset == 0)
        }
    }
    PageRows(page, failed, offset) {
        if (it.items.size > offset + 8) offset += 8 else cursor = it.next
    }
    TextButton({
        cursor = null
        offset = 0
        refresh++
    }) { Text("Refresh") }
}

@Composable
private fun PageRows(
    page: Page?,
    failed: Boolean,
    offset: Int,
    next: (Page) -> Unit,
) {
    if (failed) {
        Hint("Couldn’t refresh. Displayed results may be outdated.")
    } else if (page == null) {
        Hint("Loading…")
    }
    page?.let { result ->
        if (result.partial) Hint("Some statuses are unavailable.")
        if (result.items.isEmpty()) Hint("No matching items")
        result.items
            .drop(offset)
            .take(8)
            .forEach { item -> key(item) { ResourceRow(item) } }
        if (result.items.size > offset + 8 || result.next != null) {
            TextButton({ next(result) }) { Text("Next page") }
        }
    }
}

@Composable
private fun ResourceRow(item: Resource) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(item.title, style = MaterialTheme.typography.bodyMedium)
        Hint(item.status)
        val review = LocalAnswerActions.current.review
        item.chat?.let { id ->
            TextButton({ review?.invoke(id) }, enabled = review != null) { Text("Review in chat") }
        }
        item.media?.let { file ->
            // Only IDs returned by the authenticated library can reach native media loaders.
            when (file.type) {
                "image" -> {
                    var visible by remember { mutableStateOf(false) }
                    TextButton({ visible = !visible }) { Text(if (visible) "Hide image" else "Show image") }
                    if (visible) SavedImageCard(SavedImageReference(file.id), showActions = false)
                }
                "audio" -> ChatAudioAttachment(file.id, null)
                "video" -> ChatVideoAttachment(file.id, null)
            }
        }
    }
}
