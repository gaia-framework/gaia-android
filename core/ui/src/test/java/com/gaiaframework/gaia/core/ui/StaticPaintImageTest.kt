package com.gaiaframework.gaia.core.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StaticPaintImageTest {
    @Test
    fun acceptsSingleFrameAndRejectsAnimatedPngAndWebp() {
        for (format in listOf("png", "webp")) {
            val mime = "image/$format"
            val still = fixture("still.$format")
            assertTrue(isStaticPaintImage(still, mime))
            assertFalse(isStaticPaintImage(fixture("animated.$format"), mime))
            assertFalse(isStaticPaintImage(still.copyOf(18), mime))
        }
    }

    private fun fixture(name: String) = checkNotNull(javaClass.getResourceAsStream("/paint/$name")).use { it.readBytes() }
}
