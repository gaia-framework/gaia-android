package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.network.dto.MediaDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaMappingTest {
    @Test fun `all Library delivery paths reject unsafe or credential bearing URLs`() {
        for (type in listOf("image", "audio", "video")) {
            for (url in listOf("http://localhost/media", "file:///private", "not a URL", "https://user:secret@storage.test/media")) {
                assertNull(mapMedia(dto(type, url)).previewUrl)
            }
        }
    }

    @Test fun `safe signed transport preserves identity MIME and expiry`() {
        val item = mapMedia(dto("video", "https://storage.test/media?sig=fixture"))
        assertEquals("https://storage.test/media?sig=fixture", item.previewUrl)
        assertEquals("saved", item.id)
        assertEquals("video/mp4", item.mimeType)
        assertEquals("2099-01-01T00:00:00Z", item.urlExpiresAt)
    }

    private fun dto(
        type: String,
        url: String,
    ) = MediaDto(
        "saved",
        type,
        "$type/mp4",
        "saved.mp4",
        url,
        "2099-01-01T00:00:00Z",
        fileSize = 12,
        origin = "generated",
        status = "ready",
        createdAt = "now",
        updatedAt = "now",
    )
}
