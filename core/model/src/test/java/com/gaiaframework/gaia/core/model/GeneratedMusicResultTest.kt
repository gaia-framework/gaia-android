package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeneratedMusicResultTest {
    private val content =
        RunContent(
            "tool",
            functionName = "generate_music",
            status = "completed",
            displayResult =
                Json.parseToJsonElement(
                    """{"value":{"audio":[{"type":"audio","mediaId":"track"},{"mediaId":"track"},
                {"type":"video","mediaId":"clip"},{"mediaId":"unrelated","mimeType":"image/png"},
                {"mediaId":42},{"mediaId":" "},{"url":"https://example.test/audio.wav"}]}}""",
                ),
        )

    @Test fun completedToolUsesDistinctLibraryIdsOnly() {
        assertEquals(listOf("track"), content.generatedMusicIds())
        assertTrue(content.generatedVideoIds().isEmpty())
        assertTrue(content.copy(functionName = "other").generatedMusicIds().isEmpty())
        assertTrue(content.copy(status = "running").generatedMusicIds().isEmpty())
        assertTrue(content.copy(status = "failed").generatedMusicIds().isEmpty())
        assertTrue(content.copy(displayResult = null).generatedMusicIds().isEmpty())
    }

    @Test fun videoProjectionRemainsIndependent() {
        val clip =
            content.copy(
                functionName = "generate_video",
                displayResult = Json.parseToJsonElement("""{"videos":[{"type":"video","mediaId":"clip"}]}"""),
            )
        assertEquals(listOf("clip"), clip.generatedVideoIds())
        assertTrue(clip.generatedMusicIds().isEmpty())
    }
}
