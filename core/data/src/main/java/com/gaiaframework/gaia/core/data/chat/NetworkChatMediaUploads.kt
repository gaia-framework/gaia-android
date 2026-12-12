package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.ChatMediaUploads
import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadReceipt
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.network.ChatUploadApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.io.InputStream

internal class NetworkChatMediaUploads(
    private val api: ChatUploadApi,
) : ChatMediaUploads {
    override suspend fun uploadParts(
        source: ChatUploadSource,
        maxBytes: Long,
        partBytes: Int,
        onProgress: (ChatUploadProgress) -> Unit,
    ): ChatUploadReceipt =
        withContext(Dispatchers.IO) {
            try {
                ResumableChatUpload(api, source, maxBytes, partBytes, onProgress).save()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                throw IOException("Could not upload this attachment. Check the file and connection. Send again to resume.")
            }
        }

    override suspend fun uploadVideo(
        video: ChatUploadSource,
        maxBytes: Long,
    ): String {
        require(maxBytes > 0L && (video.sizeBytes ?: 1L) in 1L..maxBytes) {
            "Choose a nonempty MP4 within the selected model’s upload limit."
        }
        val stem =
            video.name
                .substringBeforeLast('.')
                .replace(Regex("[^a-zA-Z0-9_ .-]"), "_")
                .take(96)
                .trim(' ', '.')
        val part = MultipartBody.Part.createFormData("video", "${stem.ifBlank { "video" }}.mp4", VideoBody(video, maxBytes))
        return try {
            val receipt = api.uploadVideo(part)
            check(receipt.type == "video" && receipt.id.isNotBlank())
            receipt.id
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Document paths, signed links and provider messages must never enter the UI.
            throw IOException("Video upload failed. Check the MP4 size and connection, then try again. Your draft is still here.")
        }
    }
}

internal class VideoBody(
    private val video: ChatUploadSource,
    private val maxBytes: Long,
) : RequestBody() {
    override fun contentType() = "video/mp4".toMediaType()

    override fun contentLength(): Long = video.sizeBytes ?: -1L

    override fun isOneShot(): Boolean = true

    override fun writeTo(sink: BufferedSink) {
        try {
            video.openStream().use { copyVideo(it, sink) }
        } catch (_: RuntimeException) {
            throw IOException("Could not read this video.")
        }
    }

    private fun copyVideo(
        source: InputStream,
        sink: BufferedSink,
    ) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        val limit = video.sizeBytes ?: maxBytes
        var written = 0L
        while (true) {
            val count = source.read(buffer)
            if (count < 0) break
            if (count == 0 || count > limit - written) throw IOException("Invalid MP4 size.")
            sink.write(buffer, 0, count)
            written += count
        }
        validateLength(written)
    }

    private fun validateLength(written: Long) {
        if (written == 0L || (video.sizeBytes ?: written) != written) throw IOException("Incomplete MP4.")
    }
}
