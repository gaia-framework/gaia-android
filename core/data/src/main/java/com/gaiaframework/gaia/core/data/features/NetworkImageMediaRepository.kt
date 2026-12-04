package com.gaiaframework.gaia.core.data.features

import android.content.Context
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import com.gaiaframework.gaia.core.domain.features.ImageMediaRepository
import com.gaiaframework.gaia.core.domain.features.OriginalImage
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.di.ExternalMediaHttpClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
class NetworkImageMediaRepository
    constructor(
        private val api: MediaApi,
        client: OkHttpClient,
        private val context: Context,
        private val allowLoopbackHttp: Boolean,
        private val readDeadlineMs: Long = 45_000,
    ) : ImageMediaRepository {
        // Production DI always requires HTTPS. Only explicit isolated fixture wiring enables HTTP.
        @Inject
        constructor(
            api: MediaApi,
            @ExternalMediaHttpClient client: OkHttpClient,
            @ApplicationContext context: Context,
        ) : this(api, client, context, false)

        private val client =
            client
                .newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .callTimeout(40, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .cache(null)
                .build()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val lock = Mutex()
        private val slots = Semaphore(4)
        private val reads = mutableMapOf<String, Read>()
        private val exportLock = Mutex()
        private var sessionGeneration = 0L

        init {
            scope.launch {
                while (isActive) {
                    exportLock.withLock { cleanExports(false) }
                    delay(EXPORT_LIFETIME)
                }
            }
        }

        override suspend fun original(mediaId: String): OriginalImage {
            require(mediaId.isNotBlank()) { UNAVAILABLE }
            val read =
                lock.withLock {
                    reads[mediaId]?.also { it.waiters++ } ?: run {
                        check(reads.size < 32) { "Too many image requests. Try again shortly." }
                        val task =
                            scope.async {
                                withTimeoutOrNull(readDeadlineMs) { slots.withPermit { load(mediaId) } }
                                    ?: throw IOException(UNAVAILABLE)
                            }
                        Read(task).also { reads[mediaId] = it }
                    }
                }
            try {
                return read.task.await()
            } finally {
                withContext(NonCancellable) {
                    lock.withLock {
                        read.waiters--
                        if (read.waiters == 0) {
                            if (reads[mediaId] === read) reads.remove(mediaId)
                            read.task.cancel()
                        }
                    }
                }
            }
        }

        override suspend fun export(mediaId: String): MediaExport {
            val generation = exportLock.withLock { sessionGeneration }
            val image = original(mediaId)
            return withContext(Dispatchers.IO) {
                exportLock.withLock {
                    check(generation == sessionGeneration) { UNAVAILABLE }
                    cleanExports(false)
                    val directory = File(context.cacheDir, "media_exports/native-images/${UUID.randomUUID()}")
                    check(directory.mkdirs()) { "Could not prepare image export." }
                    val destination = File(directory, image.fileName)
                    var completed = false
                    try {
                        destination.writeBytes(image.bytes)
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", destination)
                        completed = true
                        scope.launch {
                            delay(EXPORT_LIFETIME)
                            exportLock.withLock {
                                destination.delete()
                                directory.delete()
                            }
                        }
                        MediaExport(uri.toString(), image.fileName, image.mimeType)
                    } finally {
                        if (!completed) {
                            destination.delete()
                            directory.delete()
                        }
                    }
                }
            }
        }

        override suspend fun clearPrivateState() {
            // Logout cleanup must finish even if its UI effect is cancelled by navigation/sign-in.
            withContext(NonCancellable + Dispatchers.IO) {
                lock.withLock {
                    reads.values.forEach { it.task.cancel() }
                    reads.clear()
                }
                exportLock.withLock {
                    sessionGeneration++
                    cleanExports(true)
                }
            }
        }

        private suspend fun load(id: String): OriginalImage {
            repeat(2) { attempt ->
                val item = api.media(id)
                check(item.id == id && item.type == "image" && (item.fileSize ?: 0) in 0..MAX_BYTES) { UNAVAILABLE }
                val url =
                    item.signedUrl?.toHttpUrlOrNull()?.takeIf(::isSafeDeliveryUrl)
                        ?: error(UNAVAILABLE)
                try {
                    return download(url.toString(), item.mimeType, item.fileName)
                } catch (error: ExpiredDelivery) {
                    if (attempt != 0) error(UNAVAILABLE)
                }
            }
            error(UNAVAILABLE)
        }

        private fun isSafeDeliveryUrl(url: okhttp3.HttpUrl): Boolean = ImageDeliveryUrlPolicy.isSafe(url, allowLoopbackHttp)

        private suspend fun download(
            url: String,
            mime: String,
            name: String,
        ): OriginalImage =
            suspendCancellableCoroutine { continuation ->
                val call = client.newCall(Request.Builder().url(url).build())
                // Cancel the socket to unblock the reader. The callback owns and closes
                // the response; closing its source here races Okio's in-flight read.
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(
                    object : Callback {
                        override fun onFailure(
                            call: Call,
                            e: IOException,
                        ) {
                            if (continuation.isActive) continuation.resumeWithException(IOException(UNAVAILABLE))
                        }

                        override fun onResponse(
                            call: Call,
                            response: Response,
                        ) {
                            try {
                                val image =
                                    response.use {
                                        if (it.code == 401 || it.code == 403) throw ExpiredDelivery()
                                        check(it.isSuccessful && it.body.contentLength() <= MAX_BYTES) { UNAVAILABLE }
                                        val output = ByteArrayOutputStream()
                                        it.body.byteStream().use { input ->
                                            val buffer = ByteArray(32 * 1024)
                                            while (true) {
                                                if (!continuation.isActive) throw IOException(UNAVAILABLE)
                                                val count = input.read(buffer)
                                                if (count < 0) break
                                                check(output.size().toLong() + count <= MAX_BYTES) { UNAVAILABLE }
                                                output.write(buffer, 0, count)
                                            }
                                        }
                                        validateImage(output.toByteArray(), mime, name)
                                    }
                                if (continuation.isActive) continuation.resume(image)
                            } catch (error: ExpiredDelivery) {
                                if (continuation.isActive) continuation.resumeWithException(error)
                            } catch (_: IOException) {
                                if (continuation.isActive) continuation.resumeWithException(IOException(UNAVAILABLE))
                            } catch (_: RuntimeException) {
                                if (continuation.isActive) continuation.resumeWithException(IOException(UNAVAILABLE))
                            }
                        }
                    },
                )
            }

        private fun cleanExports(all: Boolean) {
            cleanCameraCaptures(context.cacheDir, all)
            val root = File(context.cacheDir, "media_exports/native-images")
            root.listFiles()?.filter { it.isDirectory && runCatching { UUID.fromString(it.name) }.isSuccess }?.forEach { owned ->
                if (all || System.currentTimeMillis() - owned.lastModified() > EXPORT_LIFETIME) {
                    owned.listFiles()?.filter(File::isFile)?.forEach(File::delete)
                    owned.delete()
                }
            }
        }

        private class Read(
            val task: Deferred<OriginalImage>,
            var waiters: Int = 1,
        )

        private class ExpiredDelivery : IOException()

        companion object {
            private const val MAX_BYTES = 32L * 1024 * 1024
            private const val EXPORT_LIFETIME = 600_000L
            private const val UNAVAILABLE = "Image unavailable. It may have been removed or access may have changed."

            internal fun validateImage(
                bytes: ByteArray,
                mime: String,
                name: String,
            ): OriginalImage {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                validateBounds(bounds)
                check(bounds.outMimeType in setOf("image/png", "image/jpeg", "image/webp") && bounds.outMimeType == mime) { UNAVAILABLE }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1120) sample *= 2
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                checkNotNull(decoded) { UNAVAILABLE }
                decoded.recycle()
                return OriginalImage(bytes, mime, exportName(name, mime))
            }

            private fun validateBounds(bounds: BitmapFactory.Options) {
                check(bounds.outWidth in 1..32768 && bounds.outHeight in 1..32768) { UNAVAILABLE }
                check(bounds.outWidth.toLong() * bounds.outHeight <= 64_000_000) { UNAVAILABLE }
            }

            private fun exportName(
                name: String,
                mime: String,
            ): String {
                val extension =
                    when (mime) {
                        "image/jpeg" -> "jpg"
                        "image/webp" -> "webp"
                        else -> "png"
                    }
                val stem =
                    name
                        .substringBeforeLast('.', name)
                        .filter { it.isLetterOrDigit() || it in "-_ " }
                        .take(80)
                        .ifBlank { "gaia-image" }
                return "$stem.$extension"
            }
        }
    }
