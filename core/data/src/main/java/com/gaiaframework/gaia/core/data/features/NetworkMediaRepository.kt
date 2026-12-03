package com.gaiaframework.gaia.core.data.features

import android.content.Context
import androidx.core.content.FileProvider
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.di.ExternalMediaHttpClient
import com.gaiaframework.gaia.core.network.mappedApiCall
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkMediaRepository
    constructor(
        private val api: MediaApi,
        private val downloadClient: OkHttpClient,
        private val context: Context,
        private val allowLoopbackHttp: Boolean,
    ) : MediaRepository {
        // Retained app sessions always require HTTPS. Only isolated acceptance wiring permits loopback HTTP.
        @Inject
        constructor(
            api: MediaApi,
            @ExternalMediaHttpClient downloadClient: OkHttpClient,
            @ApplicationContext context: Context,
        ) :
            this(api, downloadClient, context, false)

        private val exports = PrivateMediaExports(File(context.cacheDir, "media_exports"))
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val exportJobs = Collections.synchronizedSet(mutableSetOf<Job>())

        init {
            scope.launch { exports.clean(false) }
        }

        override suspend fun clearPrivateState() {
            withContext(NonCancellable + Dispatchers.IO) {
                synchronized(exportJobs) { exportJobs.toList() }.forEach { it.cancel() }
                exports.clean(true)
            }
        }

        override suspend fun mediaPage(
            query: String?,
            type: String?,
            cursor: String?,
            oldestFirst: Boolean,
        ): MediaPage {
            val page = api.mediaPage(query, type, cursor, sort = if (oldestFirst) "oldest" else "newest")
            return MediaPage(page.items.map { mapMedia(it, allowLoopbackHttp) }, page.nextCursor)
        }

        override suspend fun removeFromLibrary(id: String) {
            api.removeFromLibrary(id)
        }

        override suspend fun media(id: String): MediaItem = mapMedia(api.media(id), allowLoopbackHttp)

        override suspend fun delete(id: String) = mappedApiCall { api.deleteMedia(id) }

        override suspend fun export(id: String): MediaExport =
            coroutineScope {
                val operation = currentCoroutineContext().job
                exportJobs.add(operation)

                try {
                    exportOriginal(id)
                } finally {
                    exportJobs.remove(operation)
                }
            }

        private suspend fun exportOriginal(id: String): MediaExport {
            val session = exports.session()
            val item = media(id)
            val url =
                item.previewUrl?.toHttpUrlOrNull()?.takeIf { ImageDeliveryUrlPolicy.isSafe(it, allowLoopbackHttp) }
                    ?: error("This media item has no secure download URL.")
            return withContext(Dispatchers.IO) {
                val fileName = "gaia-${safeName(item.id)}.${fileExtension(item)}"
                val destination = exports.prepare(session, fileName)
                var completed = false

                try {
                    downloadPrivateMedia(downloadClient, Request.Builder().url(url).build(), destination)
                    exports.complete(session, destination)
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", destination)
                    completed = true
                    scope.launch {
                        delay(PrivateMediaExports.LIFETIME_MS)
                        exports.remove(destination)
                    }
                    MediaExport(uri.toString(), fileName, item.mimeType ?: mimeType(item))
                } finally {
                    if (!completed) exports.remove(destination)
                }
            }
        }

        private fun fileExtension(item: MediaItem): String =
            item.format
                ?.lowercase()
                ?.filter(Char::isLetterOrDigit)
                ?.takeIf(String::isNotBlank)
                ?: when (item.type) {
                    "image" -> "png"
                    "audio" -> "mp3"
                    "video" -> "mp4"
                    else -> "bin"
                }

        private fun mimeType(item: MediaItem): String =
            when (item.type) {
                "image" -> "image/${fileExtension(item)}"
                "audio" -> "audio/${fileExtension(item)}"
                "video" -> "video/${fileExtension(item)}"
                else -> "application/octet-stream"
            }

        private fun safeName(value: String): String = value.filter { it.isLetterOrDigit() || it in "-_" }.take(80).ifBlank { "media" }
    }
