package com.gaiaframework.gaia.core.ui

import android.content.ContentResolver
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import com.gaiaframework.gaia.core.model.ChatUploadSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

private const val MP4_AUDIO_MIME = "audio/mp4"

private const val WAV_MIME = "audio/wav"

internal const val CHAT_AUDIO_MAX_BYTES = 18 * 1024 * 1024
internal val chatAudioMimeTypes =
    mapOf(
        "wav" to WAV_MIME,
        "mp3" to "audio/mpeg",
        "m4a" to MP4_AUDIO_MIME,
        "ogg" to "audio/ogg",
        "webm" to "audio/webm",
    )
private val aliases =
    mapOf(
        "audio/wave" to WAV_MIME,
        "audio/x-wav" to WAV_MIME,
        "audio/mp3" to "audio/mpeg",
        "audio/x-m4a" to MP4_AUDIO_MIME,
        "audio/m4a" to MP4_AUDIO_MIME,
        "application/ogg" to "audio/ogg",
    )

internal fun chatAudioMime(
    declared: String?,
    name: String,
): String? {
    val mime =
        declared
            .orEmpty()
            .substringBefore(';')
            .trim()
            .lowercase()
    val ext = name.substringAfterLast('.', "").lowercase()
    if (mime in chatAudioMimeTypes.values) return mime
    return when (mime) {
        "", "application/octet-stream" -> chatAudioMimeTypes[ext]
        "video/webm" -> "audio/webm".takeIf { ext == "webm" }
        "video/mp4" -> MP4_AUDIO_MIME.takeIf { ext == "m4a" }
        else -> aliases[mime]
    }
}

internal fun acceptedInlineMedia(
    value: String,
    kind: String,
): Boolean {
    val mimes = if (kind == "video") listOf("video/mp4") else chatAudioMimeTypes.values
    return mimes.any { value.startsWith("data:$it;base64,", ignoreCase = true) }
}

data class PickedAudio(
    val name: String,
    val mime: String,
    val bytes: ByteArray,
    val durationUs: Long? = null,
)

class AudioSelectionException(
    message: String,
) : IOException(message)

suspend fun readChatAudio(
    resolver: ContentResolver,
    uri: Uri,
): PickedAudio {
    require(uri.scheme == "content")
    val name =
        resolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }.orEmpty()
    return requireNotNull(resolver.openInputStream(uri)).use { readChatAudioStream(name, resolver.getType(uri), it) }
}

internal suspend fun readChatAudioStream(
    name: String,
    declared: String?,
    stream: InputStream,
): PickedAudio {
    val mime = supportedMime(declared, name)
    val bytes = stream.readBoundedAudio()
    return PickedAudio(name.ifBlank { "Audio clip" }, mime, bytes, audioDurationUs(bytes))
}

private suspend fun InputStream.readBoundedAudio(): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = read(buffer)
        if (count < 0) break
        if (output.size() + count > CHAT_AUDIO_MAX_BYTES) {
            throw AudioSelectionException("Choose a shorter clip. Attachments allow up to 18 MiB.")
        }
        output.write(buffer, 0, count)
    }
    if (output.size() == 0) throw AudioSelectionException("This audio file is empty.")
    return output.toByteArray()
}

/** Probe audio tracks through the selected descriptor without copying a long recording into RAM. */
fun readChatAudioSource(
    resolver: ContentResolver,
    uri: Uri,
): ChatUploadSource {
    require(uri.scheme == "content")
    val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    val info =
        resolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val name = cursor.getColumnIndex(columns[0]).takeIf { it >= 0 }?.let(cursor::getString)
            val size = cursor.getColumnIndex(columns[1]).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
            name to size?.takeIf { it >= 0 }
        }
    val name = info?.first.orEmpty()
    val mime = supportedMime(resolver.getType(uri), name)
    val duration =
        requireNotNull(resolver.openAssetFileDescriptor(uri, "r")).use { file ->
            probeAudio {
                if (file.length >= 0) {
                    setDataSource(file.fileDescriptor, file.startOffset, file.length)
                } else {
                    setDataSource(file.fileDescriptor)
                }
            }
        }
    return ChatUploadSource(name.ifBlank { "Audio clip" }, info?.second, mime, duration, uri.toString()) {
        resolver.openInputStream(uri) ?: throw IOException("Could not read this audio file.")
    }
}

private fun supportedMime(
    declared: String?,
    name: String,
): String =
    chatAudioMime(declared, name)
        ?: throw AudioSelectionException("Choose a WAV, MP3, M4A, Ogg, or audio-only WebM file.")

internal fun audioDurationUs(bytes: ByteArray): Long? =
    probeAudio {
        setDataSource(
            object : MediaDataSource() {
                override fun getSize() = bytes.size.toLong()

                override fun close() = Unit

                override fun readAt(
                    position: Long,
                    buffer: ByteArray,
                    offset: Int,
                    size: Int,
                ): Int {
                    if (position !in 0L until bytes.size.toLong()) return -1
                    val count = minOf(size, bytes.size - position.toInt())
                    bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                    return count
                }
            },
        )
    }

private fun probeAudio(configure: MediaExtractor.() -> Unit): Long? {
    val extractor = MediaExtractor()
    return try {
        extractor.configure()
        val tracks = List(extractor.trackCount) { extractor.getTrackFormat(it) }
        if (tracks.isEmpty() || tracks.any { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") != true }) {
            throw AudioSelectionException("Choose a playable audio-only file without a video track.")
        }
        tracks.filter { it.containsKey(MediaFormat.KEY_DURATION) }.maxOfOrNull { it.getLong(MediaFormat.KEY_DURATION) }
    } finally {
        extractor.release()
    }
}
