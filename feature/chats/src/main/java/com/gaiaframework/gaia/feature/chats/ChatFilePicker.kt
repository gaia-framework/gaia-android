package com.gaiaframework.gaia.feature.chats

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.ui.AudioSelectionException
import com.gaiaframework.gaia.core.ui.readChatAudio
import com.gaiaframework.gaia.core.ui.readChatAudioSource
import com.gaiaframework.gaia.core.ui.rememberChatAudioRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

private const val MP4_VIDEO_MIME = "video/mp4"

internal class ChatFilePicker(
    val photos: () -> Unit,
    val videos: () -> Unit,
    val audio: () -> Unit,
    val record: () -> Unit,
    val importing: Boolean,
)

@Composable
internal fun rememberChatFilePicker(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
): ChatFilePicker {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }

    fun attach(
        kind: String,
        uris: List<Uri>,
    ) {
        if (uris.isEmpty()) return
        val room = state.remainingAttachments(kind)
        if (uris.size > room) {
            onAction(ChatsAction.AttachmentError("Choose fewer files or remove attachments. You have room for $room more of this type."))
            return
        }
        importing = true
        scope.launch {
            try {
                val upload = state.supportsUpload(kind)
                onAction(withContext(Dispatchers.IO) { resolver.readSelection(kind, uris, upload) })
            } finally {
                importing = false
            }
        }
    }

    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { attach("image", listOfNotNull(it)) }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { attach("image", it) }
    val videos = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { attach("video", it) }
    val audio = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { attach("audio", it) }
    val record =
        rememberChatAudioRecorder(
            maxDurationSeconds = state.recordingLimitSeconds,
            onAttach = { onAction(ChatsAction.AddImage(it.name, it.mime, it.bytes, it.durationUs)) },
            onError = { onAction(ChatsAction.AttachmentError(it)) },
        )
    return ChatFilePicker(
        photos = {
            val available = state.remainingAttachments("image")
            val request = PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
            if (available > 1) {
                photos.launch(request.setMaxItems(available).setOrderedSelection(true).build())
            } else {
                photo.launch(request.build())
            }
        },
        videos = { videos.launch(arrayOf(MP4_VIDEO_MIME)) },
        audio = { audio.launch(arrayOf("audio/*", "application/ogg", "video/webm", MP4_VIDEO_MIME, "application/octet-stream")) },
        record = record,
        importing = importing,
    )
}

// Reject a failed selection as a unit. The reducer checks the complete current draft again on delivery.
private suspend fun ContentResolver.readSelection(
    kind: String,
    uris: List<Uri>,
    upload: Boolean,
): ChatsAction {
    if (upload) return readUploadSelection(kind, uris)
    var total = 0L
    val files = mutableListOf<ChatsAction.AddImage>()
    for (uri in uris) {
        val file = readAttachment(kind, uri)
        if (file !is ChatsAction.AddImage) return file
        total += file.bytes.size
        if (total > MAX_CHAT_MEDIA_BYTES) return ChatsAction.AttachmentError("Choose smaller files (up to 18 MiB total).")
        files += file
    }
    return ChatsAction.AddFiles(files)
}

private suspend fun ContentResolver.readAttachment(
    kind: String,
    uri: Uri,
): ChatsAction =
    try {
        attachmentFor(kind, uri)
    } catch (error: AudioSelectionException) {
        ChatsAction.AttachmentError(error.message.orEmpty())
    } catch (_: java.io.IOException) {
        ChatsAction.AttachmentError("Could not read this file.")
    } catch (_: SecurityException) {
        ChatsAction.AttachmentError("Access to this file was denied.")
    } catch (canceled: kotlinx.coroutines.CancellationException) {
        throw canceled
    } catch (_: RuntimeException) {
        ChatsAction.AttachmentError("Choose a supported file.")
    }

private suspend fun ContentResolver.attachmentFor(
    kind: String,
    uri: Uri,
): ChatsAction =
    when (kind) {
        "audio" -> readChatAudio(this, uri).let { ChatsAction.AddImage(it.name, it.mime, it.bytes, it.durationUs) }
        "video" -> readMp4Attachment(uri)
        else -> readImage(uri) ?: ChatsAction.AttachmentError("Choose a readable image up to 15 MiB.")
    }

private fun ContentResolver.readMp4Attachment(uri: Uri): ChatsAction {
    if (getType(uri) != MP4_VIDEO_MIME) return ChatsAction.AttachmentError("Choose an MP4 video.")
    val limit = MAX_CHAT_MEDIA_BYTES
    val bytes = openInputStream(uri)?.use { it.readUpTo(limit + 1) }
    return when {
        bytes == null || bytes.isEmpty() -> ChatsAction.AttachmentError("Could not read this video.")
        bytes.size > limit -> ChatsAction.AttachmentError("Video messages allow up to 18 MiB of attachments.")
        else -> ChatsAction.AddImage(displayName(uri) ?: "Video.mp4", MP4_VIDEO_MIME, bytes)
    }
}

internal fun ContentResolver.readImage(
    uri: Uri,
    fallbackName: String? = null,
): ChatsAction.AddImage? {
    val bytes = openInputStream(uri)?.use { input -> input.readUpTo(MAX_ATTACHMENT_BYTES + 1) } ?: return null

    if (bytes.size > MAX_ATTACHMENT_BYTES) return null

    val mimeType = getType(uri) ?: "image/jpeg"
    if (!mimeType.startsWith("image/")) return null

    return ChatsAction.AddImage(displayName(uri) ?: fallbackName ?: "Photo", mimeType, bytes)
}

internal fun InputStream.readUpTo(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)

    while (output.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - output.size()))

        if (read <= 0) break
        output.write(buffer, 0, read)
    }

    return output.toByteArray()
}

private fun ContentResolver.displayName(uri: Uri): String? =
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        cursor.getString(0)
    }

private const val MAX_ATTACHMENT_BYTES = 15 * 1024 * 1024

private fun ContentResolver.readUploadSelection(
    kind: String,
    uris: List<Uri>,
): ChatsAction =
    try {
        ChatsAction.AddUploads(uris.map { if (kind == "audio") readChatAudioSource(this, it) else videoSource(it) })
    } catch (error: AudioSelectionException) {
        ChatsAction.AttachmentError(error.message.orEmpty())
    } catch (_: java.io.IOException) {
        ChatsAction.AttachmentError("Choose a readable $kind file from your device.")
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        ChatsAction.AttachmentError("Choose a supported $kind file from your device.")
    }

private fun ContentResolver.videoSource(uri: Uri): ChatUploadSource {
    require(uri.scheme == "content" && getType(uri) == MP4_VIDEO_MIME)
    val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    val info =
        query(uri, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val name = cursor.getColumnIndex(columns[0]).takeIf { it >= 0 }?.let(cursor::getString)
            val size = cursor.getColumnIndex(columns[1]).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
            name to size?.takeIf { it >= 0 }
        }
    return ChatUploadSource(info?.first ?: "Video.mp4", info?.second) {
        openInputStream(uri) ?: throw java.io.IOException("Could not read this MP4.")
    }
}
