package com.gaiaframework.gaia.core.network.stream

import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptionEventReaderTest {
    @Test fun `SSE frames preserve multiline data and ignore comments`() {
        val reader = TranscriptionEventReader(Buffer().writeUtf8(": heartbeat\n\nevent: message\ndata: {\ndata: \"text\":1}\n\n"))
        assertEquals("{\n\"text\":1}", reader.next())
        assertNull(reader.next())
    }

    @Test fun `EOF inside an event is not a completed transcript`() {
        val reader = TranscriptionEventReader(Buffer().writeUtf8("data: incomplete\n"))
        assertTrue(runCatching { reader.next() }.isFailure)
    }

    @Test fun `ignored oversized fields are bounded too`() {
        val reader = TranscriptionEventReader(Buffer().writeUtf8(":" + "x".repeat(1_048_577) + "\n\n"))
        assertTrue(runCatching { reader.next() }.isFailure)
    }
}
