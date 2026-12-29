package com.gaiaframework.gaia.core.data.features

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.ResponseBody
import okio.Buffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Retrofit @Streaming avoids pre-buffering. Cancellation closes a blocked network read. */
internal suspend fun ResponseBody.readBoundedBytes(
    limit: Int,
    sizeError: String,
): ByteArray =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { close() }
        Dispatchers.IO.dispatch(continuation.context) {
            runCatching {
                use {
                    val output = readBuffer(limit, sizeError) { continuation.isActive }
                    if (continuation.isActive) continuation.resume(output.readByteArray())
                }
            }.onFailure { error ->
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    }

private fun ResponseBody.readBuffer(
    limit: Int,
    sizeError: String,
    active: () -> Boolean,
): Buffer {
    check(contentLength() <= limit) { sizeError }
    val output = Buffer()
    val input = source()
    while (active()) {
        val remaining = limit - output.size
        if (input.read(output, minOf(8192L, remaining + 1)) == -1L) break
        check(output.size <= limit) { sizeError }
    }
    return output
}
