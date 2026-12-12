package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.gaiaframework.gaia.core.ui.ChatAudioPlayback
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.MessageInputState
import java.util.Base64

@androidx.annotation.StringRes
internal fun ChatsUiState.attachmentHint(): Int =
    when {
        acceptsInput("audio") && acceptsInput("video") -> R.string.gaia_chats_hint_audio_video
        acceptsInput("audio") -> R.string.gaia_chats_hint_audio
        acceptsInput("video") -> R.string.gaia_chats_hint_video
        else -> R.string.gaia_chats_hint_message
    }

internal fun ChatsUiState.messageInputState(
    issue: String?,
    importing: Boolean,
) = MessageInputState(
    text = draft,
    attachmentCount = attachments.size + savedImages.size,
    sending = hasCancellableRun,
    uploading = uploadingMedia,
    canAddPhotos = !importing && remainingAttachments("image") > 0,
    canAddAudio = !importing && remainingAttachments("audio") > 0,
    canAddVideo = !importing && remainingAttachments("video") > 0,
    canSend =
        !importing &&
            (draft.isNotBlank() || attachments.isNotEmpty() || savedImages.isNotEmpty()) &&
            !runWriteBlocked &&
            issue == null,
)

@Composable
internal fun DraftMediaAttachments(
    attachments: List<ChatImageAttachment>,
    onAction: (ChatsAction) -> Unit,
    enabled: Boolean = true,
) {
    if (attachments.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = minOf(maxWidth, 264.dp)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            attachments.forEach { attachment ->
                key(attachment.id) {
                    DraftAttachment(attachment, enabled, Modifier.width(cardWidth)) {
                        onAction(ChatsAction.RemoveImage(attachment.id))
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftAttachment(
    file: ChatImageAttachment,
    enabled: Boolean,
    modifier: Modifier,
    remove: () -> Unit,
) {
    val kind = attachmentKind(file.mimeType)
    val icon =
        when (kind) {
            "video" -> Icons.Outlined.Videocam
            "audio" -> Icons.Outlined.AudioFile
            else -> Icons.Outlined.Image
        }
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column {
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    file.displayName,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                GaiaIconButton(
                    stringResource(R.string.gaia_chats_remove_attachment, file.displayName),
                    Icons.Outlined.Close,
                    remove,
                    enabled = enabled,
                )
            }
            if (kind == "audio") {
                val local = file.uploadSource?.previewUri?.toUri()
                ChatAudioPlayback(file.mediaId, local, file.displayName) { file.inlineAudioPreview() }
            }
        }
    }
}

@Composable
internal fun AttachmentStatus(
    state: ChatsUiState,
    issue: String?,
    importing: Boolean,
    live: Boolean,
) {
    val announcement = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when {
        issue != null ->
            Text(
                issue,
                modifier = announcement,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        importing -> Text(stringResource(R.string.gaia_chats_importing_files), modifier = announcement)
        !live -> AttachmentCount(state)
    }
}

@Composable
private fun AttachmentCount(state: ChatsUiState) {
    val max = state.inputLimits?.maxAttachments ?: return
    val count = state.attachments.size + state.savedImages.size
    if (count > 0) {
        Text(
            stringResource(R.string.gaia_chats_attachment_count, count, max),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Recordings stay in memory. Picked documents play directly through their temporary content URI. */
private fun ChatImageAttachment.inlineAudioPreview(): String? {
    if (mediaId != null || uploadSource?.previewUri != null) return null
    val source = uploadSource ?: return "data:$mimeType;base64,$base64"
    val bytes = source.openStream().use { it.readUpTo(MAX_CHAT_MEDIA_BYTES + 1) }
    require(bytes.size <= MAX_CHAT_MEDIA_BYTES)
    return "data:$mimeType;base64," + Base64.getEncoder().encodeToString(bytes)
}
