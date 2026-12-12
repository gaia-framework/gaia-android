package com.gaiaframework.gaia.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatAudioFileTest {
    @Test fun acceptedMimeTypesAreCanonical() {
        val cases =
            listOf(
                Triple("audio/x-wav", "field.wav", "audio/wav"),
                Triple("audio/mp3", "sound.mp3", "audio/mpeg"),
                Triple("video/mp4", "Voice.M4A", "audio/mp4"),
                Triple("application/ogg", "note.ogg", "audio/ogg"),
                Triple("video/webm", "note.webm", "audio/webm"),
                Triple("audio/webm;codecs=opus", "note.webm", "audio/webm"),
                Triple("application/octet-stream", "note.MP3", "audio/mpeg"),
            )
        cases.forEach { (declared, name, canonical) -> assertEquals(canonical, chatAudioMime(declared, name)) }
        assertNull(chatAudioMime("video/mp4", "clip.mp4"))
        assertNull(chatAudioMime("text/html", "not-audio.wav"))
        assertNull(chatAudioMime(null, "unsupported.flac"))
    }

    @Test fun inlinePlayerAcceptsOnlyTheExpectedMedia() {
        assertTrue(acceptedInlineMedia("data:audio/mp4;base64,AQID", "audio"))
        assertTrue(acceptedInlineMedia("data:audio/webm;base64,AQID", "audio"))
        assertFalse(acceptedInlineMedia("data:video/mp4;base64,AQID", "audio"))
        assertFalse(acceptedInlineMedia("data:text/html;base64,AQID", "audio"))
        assertFalse(acceptedInlineMedia("data:audio/mp4;base64,AQID", "video"))
    }
}
