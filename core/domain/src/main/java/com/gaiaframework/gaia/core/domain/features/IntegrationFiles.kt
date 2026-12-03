package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.IntegrationDownload

interface IntegrationFiles {
    val endpoint: String

    suspend fun fetch(file: IntegrationDownload): IntegrationFile
}

class IntegrationFile(
    val bytes: ByteArray,
    val name: String,
    val mime: String,
)
