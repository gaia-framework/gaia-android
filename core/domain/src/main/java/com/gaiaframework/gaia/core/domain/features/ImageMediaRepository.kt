package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.MediaExport

class OriginalImage(
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String,
)

interface ImageMediaRepository {
    suspend fun original(mediaId: String): OriginalImage

    suspend fun export(mediaId: String): MediaExport

    suspend fun clearPrivateState()
}
