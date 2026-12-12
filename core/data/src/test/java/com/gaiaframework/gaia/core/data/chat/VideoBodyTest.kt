package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.ChatUploadSource
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class VideoBodyTest {
    @Test fun readsUnknownLengthInBoundedChunksAndHandlesInaccurateMetadata() {
        val bytes = ByteArray(DEFAULT_BUFFER_SIZE + 1)
        val unknown = ChatUploadSource("clip.mp4", null) { bytes.inputStream() }
        val body = VideoBody(unknown, bytes.size.toLong())
        val sink = Buffer()
        assertEquals(-1L, body.contentLength())
        assertTrue(body.isOneShot())
        body.writeTo(sink)
        assertEquals(bytes.size.toLong(), sink.size)
        val limited = Buffer()
        val overflow = runCatching { VideoBody(unknown, DEFAULT_BUFFER_SIZE.toLong()).writeTo(limited) }
        assertTrue(overflow.exceptionOrNull() is IOException)
        assertEquals(DEFAULT_BUFFER_SIZE.toLong(), limited.size)
        val short = ChatUploadSource("clip.mp4", 10L) { byteArrayOf(1).inputStream() }
        assertTrue(runCatching { VideoBody(short, 10L).writeTo(Buffer()) }.exceptionOrNull() is IOException)
    }
}
