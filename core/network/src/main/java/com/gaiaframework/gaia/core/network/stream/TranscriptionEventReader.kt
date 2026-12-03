package com.gaiaframework.gaia.core.network.stream

import okio.BufferedSource
import java.io.EOFException
import java.io.IOException

/** Preserve SSE blank-line framing and bound every frame, including ignored fields. */
class TranscriptionEventReader(
    private val source: BufferedSource,
) {
    fun next(): String? {
        val data = mutableListOf<String>()
        var size = 0
        while (!source.exhausted()) {
            val line = readLine()
            size += line.length
            if (size > MAX_EVENT_BYTES) throw IOException("The transcript event exceeded its size limit.")
            if (line.isEmpty()) {
                if (data.isNotEmpty()) return data.joinToString("\n")
                size = 0
            } else if (line.startsWith("data:")) {
                data += line.substringAfter(':').trimStart()
            }
        }
        if (data.isNotEmpty()) throw IOException("The transcript stream ended inside an event.")
        return null
    }

    private fun readLine(): String =
        try {
            source.readUtf8LineStrict(MAX_EVENT_BYTES)
        } catch (_: EOFException) {
            throw IOException("The transcript stream ended inside an event.")
        }

    companion object {
        const val MAX_EVENT_BYTES = 1_048_576L
    }
}
