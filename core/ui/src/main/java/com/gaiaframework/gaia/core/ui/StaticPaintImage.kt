package com.gaiaframework.gaia.core.ui

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** BitmapFactory returns only the first frame of APNG and animated WebP. Walk chunk headers without decoding frame payloads. */
internal fun isStaticPaintImage(
    bytes: ByteArray,
    mimeType: String?,
): Boolean =
    when (mimeType) {
        "image/jpeg" -> true
        "image/png" -> inspectImageChunks(bytes, format = PaintContainer.PNG)
        "image/webp" -> inspectImageChunks(bytes, format = PaintContainer.WEBP)
        else -> false
    }

private enum class PaintContainer(
    val order: ByteOrder,
    val start: Int,
    val typeOffset: Int,
    val sizeOffset: Int,
    val overhead: Int,
) {
    PNG(ByteOrder.BIG_ENDIAN, 8, 4, 0, 12),
    WEBP(ByteOrder.LITTLE_ENDIAN, 12, 0, 4, 8),
}

private fun inspectImageChunks(
    bytes: ByteArray,
    format: PaintContainer,
): Boolean {
    val buffer = ByteBuffer.wrap(bytes).order(format.order)
    var pos = format.start
    var result: Boolean? = null
    while (result == null && pos <= bytes.size - format.overhead) {
        val type = String(bytes, pos + format.typeOffset, 4, Charsets.US_ASCII)
        val length = buffer.getInt(pos + format.sizeOffset).toLong() and 0xffffffffL
        val padding = if (format == PaintContainer.WEBP) length and 1 else 0
        val next = pos + length + format.overhead + padding
        if (next > bytes.size) break
        result =
            when (format) {
                PaintContainer.PNG -> pngChunkResult(type)
                PaintContainer.WEBP -> webpChunkResult(type, bytes, pos + 8, length)
            }
        pos = next.toInt()
    }
    return result == true
}

private fun webpChunkResult(
    type: String,
    bytes: ByteArray,
    payload: Int,
    length: Long,
): Boolean? =
    when (type) {
        "ANIM", "ANMF" -> false
        "VP8 ", "VP8L" -> true
        "VP8X" -> if (length < 10 || bytes[payload].toInt() and 2 != 0) false else null
        else -> null
    }

private fun pngChunkResult(type: String): Boolean? =
    when (type) {
        "acTL" -> false
        "IDAT" -> true
        else -> null
    }
