package com.gaiaframework.gaia.core.data.features

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal suspend fun downloadPrivateMedia(
    client: OkHttpClient,
    request: Request,
    file: File,
    maxBytes: Long = 512L * 1024 * 1024,
): PrivateDownloadMetadata =
    suspendCancellableCoroutine { continuation ->
        require(request.method == "GET") { "Private downloads require GET." }
        val call =
            client
                .newBuilder()
                .cache(null)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .addNetworkInterceptor { chain ->
                    val response = chain.proceed(chain.request())
                    if (response.code in setOf(408, 421, 429, 503)) {
                        response.close()
                        throw PrivateDownloadHttpFailure()
                    }
                    response
                }.callTimeout(120, TimeUnit.SECONDS)
                .build()
                .newCall(request)
        val responseRef = AtomicReference<Response?>(null)
        val currentCall = AtomicReference(call)
        continuation.invokeOnCancellation {
            currentCall.get().cancel()
            responseRef.get()?.close()
        }

        call.enqueue(
            object : Callback {
                private var recovered = false

                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) {
                    // Recover one interrupted GET connection, never HTTP errors or partial-body copies.
                    val canRecover = !call.isCanceled() && !recovered && e !is PrivateDownloadHttpFailure
                    if (continuation.isActive && canRecover) {
                        recovered = true
                        val retry = call.clone()
                        currentCall.set(retry)
                        if (continuation.isActive) retry.enqueue(this) else retry.cancel()
                        return
                    }

                    if (continuation.isActive) continuation.resumeWithException(IOException("Media download failed."))
                }

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) {
                    responseRef.set(response)
                    try {
                        val metadata =
                            response.use {
                                copyBoundedMedia(it, file, maxBytes) { continuation.isActive }
                                val type = it.body.contentType()
                                PrivateDownloadMetadata(it.header("Content-Disposition"), type?.let { "${it.type}/${it.subtype}" })
                            }
                        if (continuation.isActive) continuation.resume(metadata)
                    } catch (_: Exception) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                IOException("Media download failed or exceeds the export limit."),
                            )
                        }
                    } finally {
                        // Cancellation can resume the caller before this callback releases its file handle.
                        if (continuation.isCancelled) file.delete()
                    }
                }
            },
        )
    }

private fun copyBoundedMedia(
    response: Response,
    file: File,
    maxBytes: Long,
    active: () -> Boolean,
) {
    check(response.isSuccessful && response.body.contentLength() <= maxBytes)
    response.body.byteStream().use { input ->
        file.outputStream().use { output ->
            copyBoundedStream(input, output, maxBytes, active)
        }
    }
}

private class PrivateDownloadHttpFailure : IOException("Media download was unavailable.")

private fun copyBoundedStream(
    input: InputStream,
    output: OutputStream,
    maxBytes: Long,
    active: () -> Boolean,
) {
    val buffer = ByteArray(32 * 1024)
    var total = 0L

    while (true) {
        check(active())
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        check(total <= maxBytes)
        output.write(buffer, 0, count)
    }
}
