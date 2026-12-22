package com.gaiaframework.gaia.core.data.features

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.gaiaframework.gaia.core.data.chat.ResumableChatUpload
import com.gaiaframework.gaia.core.domain.features.MediaCreationRepository
import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.GenerationRequest
import com.gaiaframework.gaia.core.model.LayerDocumentRequest
import com.gaiaframework.gaia.core.model.LibraryUpload
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.network.MediaCreationApi
import com.gaiaframework.gaia.core.network.mappedApiCall
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import javax.inject.Inject

class NetworkMediaCreationRepository
    @Inject
    constructor(
        private val api: MediaCreationApi,
        @ApplicationContext private val context: Context,
    ) : MediaCreationRepository {
        override suspend fun models(kind: String): List<GenerationModel> {
            if (kind != "music") return mappedApiCall { api.models(kind) }.models

            val catalog = mappedApiCall { api.listMusicModels() }
            return catalog.models.sortedByDescending { it.id == catalog.defaultModel }
        }

        override suspend fun uploadAudio(
            source: ChatUploadSource,
            maxBytes: Long,
            partBytes: Int,
            progress: (ChatUploadProgress) -> Unit,
        ): MediaItem =
            withContext(Dispatchers.IO) {
                require(source.mimeType == "audio/mpeg" || source.mimeType == "audio/wav")
                mapMedia(ResumableChatUpload(api, source, maxBytes, partBytes, progress).saveMedia())
            }

        override suspend fun generate(
            kind: String,
            request: GenerationRequest,
        ): List<MediaItem> {
            val response =
                when (kind) {
                    "music" ->
                        mappedApiCall { api.music(request) }
                    "video" ->
                        mappedApiCall { api.video(request) }
                    "image" ->
                        mappedApiCall { api.image(request) }
                    else -> error("Unknown media type.")
                }
            return response.media
                .filter { it.type == (if (kind == "music") "audio" else kind) }
                .map { mapMedia(it) }
                .also { check(it.isNotEmpty()) }
        }

        override suspend fun describe(uri: String): LibraryUpload =
            withContext(Dispatchers.IO) {
                val source = Uri.parse(uri)
                require(source.scheme == "content")
                val resolver = context.contentResolver
                val mime = resolver.getType(source)
                require(mime in imageTypes)
                val name =
                    resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                LibraryUpload(
                    uri,
                    name
                        ?.substringBeforeLast('.')
                        ?.take(160)
                        .orEmpty()
                        .ifBlank { "Image" },
                    requireNotNull(mime),
                )
            }

        override suspend fun upload(file: LibraryUpload): MediaItem =
            withContext(Dispatchers.IO) {
                val source = Uri.parse(file.uri)
                require(source.scheme == "content" && file.mimeType in imageTypes)
                val bytes =
                    requireNotNull(context.contentResolver.openInputStream(source)).use { stream ->
                        val buffer = ByteArray(8192)
                        val output = ByteArrayOutputStream()
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = stream.read(buffer)
                            if (count < 0) break
                            require(output.size() + count <= MAX_BYTES)
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                val suffix = "." + imageTypes.getValue(file.mimeType)
                val name =
                    file.name
                        .trim()
                        .replace(Regex("""[\p{Cntrl}/\\]"""), "_")
                        .take(160)
                        .ifBlank { "Image" }
                val part =
                    MultipartBody.Part.createFormData(
                        "image",
                        if (name.endsWith(suffix, true)) name else name + suffix,
                        bytes.toRequestBody(file.mimeType.toMediaType()),
                    )
                mapMedia(api.upload(part))
            }

        override suspend fun layerDocument(request: LayerDocumentRequest): String = mappedApiCall { api.layerDocument(request) }.svg

        override suspend fun notifyVideo(
            mediaId: String?,
            preview: String,
        ) {
            api.notify(
                buildJsonObject {
                    put("type", if (mediaId == null) "media.video_failed" else "media.video_saved")
                    put("title", if (mediaId == null) "Video generation needs attention" else "Video saved")
                    put("preview", preview.take(160))
                    if (mediaId != null) {
                        put("sourceType", "media")
                        put("sourceId", mediaId)
                    }
                    putJsonObject("action") {
                        put("type", "open_url")
                        put("label", if (mediaId == null) "Open library" else "View video")
                        put("href", if (mediaId == null) "/library" else "/library?video=" + Uri.encode(mediaId))
                    }
                },
            )
        }

        private companion object {
            const val MAX_BYTES = 20 * 1024 * 1024
            val imageTypes = mapOf("image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp")
        }
    }
