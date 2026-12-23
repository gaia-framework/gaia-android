package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.GenerationRequest
import com.gaiaframework.gaia.core.model.LayerDocumentRequest
import com.gaiaframework.gaia.core.model.LibraryUpload
import com.gaiaframework.gaia.core.model.MediaItem

interface MediaCreationRepository {
    suspend fun models(kind: String): List<GenerationModel>

    suspend fun generate(
        kind: String,
        request: GenerationRequest,
    ): List<MediaItem>

    suspend fun uploadAudio(
        source: ChatUploadSource,
        maxBytes: Long,
        partBytes: Int,
        progress: (ChatUploadProgress) -> Unit,
    ): MediaItem

    suspend fun describe(uri: String): LibraryUpload

    suspend fun upload(file: LibraryUpload): MediaItem

    suspend fun layerDocument(request: LayerDocumentRequest): String

    suspend fun notifyVideo(
        mediaId: String?,
        preview: String,
    )
}
