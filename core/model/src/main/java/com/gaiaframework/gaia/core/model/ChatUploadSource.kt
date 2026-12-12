package com.gaiaframework.gaia.core.model

import java.io.InputStream

/** Reopenable attachment for hashing and streaming. Never persist an attachment or its temporary read grant. */
class ChatUploadSource(
    val name: String,
    val sizeBytes: Long?,
    val mimeType: String = "video/mp4",
    val audioDurationUs: Long? = null,
    val previewUri: String? = null,
    val openStream: () -> InputStream,
)

data class ChatUploadProgress(
    val processedBytes: Long,
    val totalBytes: Long?,
    val hashing: Boolean,
)

data class ChatUploadReceipt(
    val mediaId: String,
    val sizeBytes: Long?,
)
