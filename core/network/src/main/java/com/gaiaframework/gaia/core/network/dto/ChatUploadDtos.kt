package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class ChatUploadManifestDto(
    val fileName: String,
    val mimeType: String,
    val size: Long,
    val partHashes: List<String>,
)

@Serializable
data class ChatUploadSessionDto(
    val uploadId: String,
    val missingParts: List<Int>,
)
