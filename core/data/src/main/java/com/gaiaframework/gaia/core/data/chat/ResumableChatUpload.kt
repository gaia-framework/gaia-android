package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadReceipt
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.network.ChatUploadApi
import com.gaiaframework.gaia.core.network.dto.ChatUploadManifestDto
import com.gaiaframework.gaia.core.network.dto.ChatUploadSessionDto
import com.gaiaframework.gaia.core.network.dto.MediaDto
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InputStream
import java.security.MessageDigest

/** The same manifest resumes the server session. Only one part and the hashes live in memory. */
internal class ResumableChatUpload(
    private val api: ChatUploadApi,
    private val source: ChatUploadSource,
    private val maxBytes: Long,
    private val partBytes: Int,
    private val progress: (ChatUploadProgress) -> Unit,
) {
    suspend fun save(): ChatUploadReceipt = upload { receipt, bytes -> ChatUploadReceipt(receipt.id, bytes) }

    suspend fun saveMedia(): MediaDto = upload { receipt, _ -> receipt }

    private suspend fun <T> upload(result: (MediaDto, Long) -> T): T {
        require(partBytes in 1..MAX_PART_BYTES)
        require((source.sizeBytes ?: 1L) in 1..maxBytes)
        val buffer = ByteArray(partBytes)
        val manifest = manifest(buffer)
        val session = api.beginUpload(manifest)
        require(session.uploadId.isNotBlank())
        require(session.missingParts.all { it in manifest.partHashes.indices })
        sendMissing(buffer, manifest, session)
        currentCoroutineContext().ensureActive()
        val receipt = api.completeUpload(session.uploadId, JsonObject(emptyMap()))
        check(receipt.id.isNotBlank() && receipt.type == source.mimeType.substringBefore('/'))
        return result(receipt, manifest.size)
    }

    private suspend fun manifest(buffer: ByteArray): ChatUploadManifestDto {
        val hashes = mutableListOf<String>()
        val size =
            readParts(buffer) { index, length, processed ->
                check(index < MAX_PARTS)
                hashes.add(buffer.hash(length))
                progress(ChatUploadProgress(processed, source.sizeBytes, hashing = true))
            }
        val name =
            source.name
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .filterNot(Char::isISOControl)
                .trim()
        return ChatUploadManifestDto(name.ifEmpty { "attachment" }, source.mimeType, size, hashes)
    }

    private suspend fun sendMissing(
        buffer: ByteArray,
        manifest: ChatUploadManifestDto,
        session: ChatUploadSessionDto,
    ) {
        val missing = session.missingParts.toSet()
        var uploaded = manifest.size - missing.sumOf { minOf(partBytes.toLong(), manifest.size - it.toLong() * partBytes) }
        progress(ChatUploadProgress(uploaded, manifest.size, hashing = false))
        if (missing.isEmpty()) return

        val size =
            readParts(buffer) { index, length, _ ->
                if (index in missing) {
                    check(buffer.hash(length) == manifest.partHashes[index])
                    api.uploadPart(session.uploadId, index, buffer.toRequestBody(BINARY, 0, length))
                    uploaded += length
                    progress(ChatUploadProgress(uploaded, manifest.size, hashing = false))
                }
            }
        check(size == manifest.size && uploaded == size)
    }

    private suspend fun readParts(
        buffer: ByteArray,
        consume: suspend (Int, Int, Long) -> Unit,
    ): Long =
        source.openStream().use { input ->
            var bytes = 0L
            var index = 0
            while (true) {
                val length = input.readPart(buffer)
                if (length == 0) break
                bytes += length
                require(bytes <= (source.sizeBytes ?: maxBytes))
                consume(index++, length, bytes)
            }
            require(bytes > 0 && bytes == (source.sizeBytes ?: bytes))
            bytes
        }

    private suspend fun InputStream.readPart(buffer: ByteArray): Int {
        var offset = 0
        while (offset < buffer.size) {
            currentCoroutineContext().ensureActive()
            val count = read(buffer, offset, minOf(64 * 1024, buffer.size - offset))
            if (count < 0) break
            check(count > 0)
            offset += count
        }
        return offset
    }

    private fun ByteArray.hash(length: Int): String {
        val sha = MessageDigest.getInstance("SHA-256")
        sha.update(this, 0, length)
        return sha.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        val BINARY = "application/octet-stream".toMediaType()
        const val MAX_PART_BYTES = 32 * 1024 * 1024
        const val MAX_PARTS = 8192
    }
}
