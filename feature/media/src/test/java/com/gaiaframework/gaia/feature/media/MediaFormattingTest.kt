package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.model.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaFormattingTest {
    private val stored = MediaItem("id", "0-0123456789abcdef0123456789.png", "image", null, null, status = "completed")

    @Test fun storageNamesUseThePromptOrMediaType() {
        assertEquals("A reading light", stored.copy(prompt = "  A reading light  ").libraryTitle())
        assertEquals("Image", stored.libraryTitle())
        assertEquals("a".repeat(80) + "…", stored.copy(prompt = "a".repeat(81)).libraryTitle())
    }

    @Test fun chosenImageNamesStayVisibleWhenAPromptIsAvailable() {
        val named = stored.copy(name = "Lamp.png", prompt = "A reading light")
        assertEquals("Lamp.png", named.libraryTitle())
        assertEquals("A reading light", named.copy(type = "video", name = "Lamp.mp4").libraryTitle())
    }
}
