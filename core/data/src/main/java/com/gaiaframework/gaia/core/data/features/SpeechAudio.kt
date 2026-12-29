package com.gaiaframework.gaia.core.data.features

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException

private const val MPEG_MIME = "audio/mpeg"

private const val WAV_MIME = "audio/wav"

internal data class SpeechAudio(
    val bytes: ByteArray,
    val mimeType: String,
    val extension: String,
)

/** Once persistence starts, complete its durable result before honoring cancellation. */
internal suspend fun <T> commitSpeechFile(
    file: File,
    bytes: ByteArray,
    persist: suspend () -> T,
): T {
    currentCoroutineContext().ensureActive()
    return withContext(NonCancellable + Dispatchers.IO) {
        var committed = false
        try {
            file.outputStream().use { it.write(bytes) }
            val result = persist()
            committed = true
            result
        } finally {
            if (!committed) file.removeTemporaryCopy()
        }
    }
}

/** Keep metadata available for retry when the user asks to remove a saved clip. */
internal fun removeSpeechClip(file: File) {
    if (!file.delete() && file.exists()) throw IOException("Could not delete the saved speech clip.")
}

internal fun speechAudio(
    bytes: ByteArray,
    declaredType: String? = null,
): SpeechAudio {
    val format =
        when {
            isWave(bytes) -> WAV_MIME to "wav"
            bytes.prefix("ID3") || isMpegFrame(bytes) ->
                MPEG_MIME to "mp3"
            bytes.prefix("OggS") -> "audio/ogg" to "ogg"
            bytes.prefix("fLaC") -> "audio/flac" to "flac"
            bytes.prefix("ftyp", 4) -> "audio/mp4" to "m4a"
            else -> declaredAudioFormat(declaredType)
        }
    return SpeechAudio(bytes, format.first, format.second)
}

private fun ByteArray.prefix(
    text: String,
    offset: Int = 0,
): Boolean = size >= offset + text.length && text.indices.all { this[offset + it] == text[it].code.toByte() }

private fun isWave(bytes: ByteArray) =
    bytes.size >= 12 &&
        bytes.copyOfRange(0, 4).contentEquals("RIFF".toByteArray()) &&
        bytes.copyOfRange(8, 12).contentEquals("WAVE".toByteArray())

private fun isMpegFrame(bytes: ByteArray) = bytes.size >= 2 && bytes[0] == 0xff.toByte() && (bytes[1].toInt() and 0xe0) == 0xe0

private fun declaredAudioFormat(type: String?): Pair<String, String> =
    when (type?.substringBefore(';')) {
        WAV_MIME, "audio/x-wav" -> WAV_MIME to "wav"
        MPEG_MIME, "audio/mp3" -> MPEG_MIME to "mp3"
        else -> "application/octet-stream" to "bin"
    }

internal suspend fun readSpeechAudio(body: ResponseBody): SpeechAudio {
    val bytes = body.readBoundedBytes(MAX_AUDIO_BYTES, "Speech audio exceeds the size limit.")
    check(bytes.isNotEmpty()) { "GAIA returned empty speech audio." }
    return speechAudio(bytes, body.contentType()?.toString())
}

private const val MAX_AUDIO_BYTES = 32 * 1024 * 1024
