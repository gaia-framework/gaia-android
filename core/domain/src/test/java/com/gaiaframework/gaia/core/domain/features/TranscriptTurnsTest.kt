package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.LiveTranscriptEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTurnsTest {
    @Test fun `final text cannot be replaced by late partial or duplicate sequence`() {
        val turns = TranscriptTurns()
        assertTrue(turns.accept(event(1, "a", "draft")))
        assertTrue(turns.provisional)
        turns.accept(event(2, "a", "complete", final = true))
        turns.accept(event(3, "a", "late partial"))
        assertFalse(turns.accept(event(2, "b", "duplicate")))
        assertFalse(turns.accept(event(4, "b", "wrong session").copy(sessionId = "other")))
        assertEquals("complete", turns.result().text)
        assertEquals(
            "complete",
            turns
                .result()
                .segments
                .single()
                .text,
        )
        assertFalse(turns.provisional)
    }

    @Test fun `late predecessor is ordered before its successor and speaker timing survives`() {
        val turns = TranscriptTurns()
        turns.accept(event(1, "b", "Second", "a", true))
        turns.accept(event(2, "a", "First", final = true).copy(speaker = "speaker-1", startSeconds = 0.2, endSeconds = 1.5))
        assertEquals("First\nSecond", turns.result().text)
        assertEquals(
            "speaker-1",
            turns
                .result()
                .segments
                .first()
                .speaker,
        )
        assertEquals(
            0.2,
            turns
                .result()
                .segments
                .first()
                .startSeconds,
        )
    }

    @Test fun `commit retains provisional text and malformed predecessor cycles terminate`() {
        val turns = TranscriptTurns()
        turns.accept(event(1, "a", "First", "b"))
        turns.accept(event(2, "b", "Second", "a"))
        turns.accept(event(3, "a", null, "b").copy(type = "transcription.committed"))
        assertTrue(turns.result().text.contains("First"))
        assertTrue(turns.result().text.contains("Second"))
        assertTrue(turns.provisional)
    }

    private fun event(
        sequence: Long,
        id: String,
        text: String?,
        previous: String? = null,
        final: Boolean = false,
    ) = LiveTranscriptEvent(if (final) "transcription.final" else "transcription.partial", "session", sequence, id, previous, text)
}
