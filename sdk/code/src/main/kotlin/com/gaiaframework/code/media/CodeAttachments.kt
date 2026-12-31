package com.gaiaframework.code.media

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeTransport
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.util.Base64

/** Uses the paired Code transport. Call from a worker dispatcher with caller-owned streams. */
class CodeAttachments internal constructor(
    private val transport: CodeTransport,
    private val sessionPath: (String) -> String,
) {
    private val format = Json { ignoreUnknownKeys = true }

    suspend fun upload(
        file: CodeAttachment,
        source: InputStream,
        progress: suspend (Int) -> Unit = {},
    ) {
        require(file.valid)
        val buffer = ByteArray(minOf(file.size, CHUNK_SIZE))
        var offset = 0

        while (offset < file.size) {
            val count = minOf(file.size - offset, buffer.size)
            var used = 0
            while (used < count) {
                val read = source.read(buffer, used, count - used)
                require(read > 0) { "Attachment is shorter than expected." }
                used += read
            }
            val next = offset + count
            if (next == file.size) require(source.read() == -1) { "Attachment grew after selection." }

            val bytes = if (count == buffer.size) buffer else buffer.copyOf(count)
            val chunk = Upload(file.id, file.name, file.mimeType, file.size, offset, Base64.getEncoder().encodeToString(bytes))
            val receipt = request<Receipt>("code/attachments", format.encodeToString(chunk))

            require(receipt.offset == next)
            require(receipt.attachment == file.takeIf { next == file.size })
            offset = next
            progress(offset)
        }
    }

    suspend fun download(
        task: String,
        file: CodeAttachment,
        consume: (ByteArray) -> Unit,
    ) {
        require(file.valid)
        val path = sessionPath(task) + "/attachments/" + file.id
        var offset = 0

        while (offset < file.size) {
            val chunk = request<Download>("$path?offset=$offset")
            require(chunk.data.length <= CHUNK_SIZE / 3 * 4)
            val bytes = Base64.getDecoder().decode(chunk.data)
            val next = offset + bytes.size
            require(bytes.isNotEmpty() && next <= file.size && chunk.offset == next)
            require(chunk.done == (next == file.size))
            consume(bytes)
            offset = next
        }
    }

    private suspend inline fun <reified T> request(
        path: String,
        body: String? = null,
    ): T {
        val result = transport.exchange(path, body)
        if (result.status !in 200..202) throw CodeFailure(result.status)
        return format.decodeFromString<T>(result.json)
    }

    @Serializable
    private class Upload(
        val id: String,
        val name: String,
        val mimeType: String,
        val size: Int,
        val offset: Int,
        val data: String,
    )

    @Serializable
    private class Receipt(
        val offset: Int,
        val attachment: CodeAttachment? = null,
    )

    @Serializable
    private class Download(
        val data: String,
        val offset: Int,
        val done: Boolean,
    )

    private companion object {
        const val CHUNK_SIZE = 196_608
    }
}
