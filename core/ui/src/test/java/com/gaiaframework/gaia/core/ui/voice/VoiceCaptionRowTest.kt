package com.gaiaframework.gaia.core.ui.voice

import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceCaptionPreview
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.VoiceTypedInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCaptionRowTest {
    @Test
    fun latestWordsKeepTheirRowAndDisappearWhenASeparateTranscriptEntryArrives() {
        val preview = VoiceCaptionPreview("turn", "user", "weather")
        val session =
            VoiceSessionState(
                live = true,
                connection = VoiceConnectionState.ACTIVE,
                typedInputs = listOf(VoiceTypedInput("input", "Hi", afterCaptionId = null)),
                captionPreviews = listOf(preview),
            )
        val updated = session.copy(captionPreviews = listOf(preview.copy(text = "weather today")))
        val rows = voiceCaptionRows(updated)
        assertEquals(voiceCaptionRows(session).last().id, rows.last().id)
        assertEquals(listOf("Hi", "weather today"), rows.map { it.text })
        assertTrue(rows.last().partial)

        val final = VoiceCaption("line", "question", "user", "Weather today?", 1, 0, 1, false)
        val saved = voiceCaptionRows(session.copy(captions = listOf(final), captionPreviews = emptyList()))
        assertEquals(listOf("Hi", "Weather today?"), saved.map { it.text })
        assertFalse(saved.last().partial)
    }
}
