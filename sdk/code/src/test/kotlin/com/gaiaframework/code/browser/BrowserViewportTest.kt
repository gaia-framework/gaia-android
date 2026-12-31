package com.gaiaframework.code

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserViewportTest {
    private val adaptive =
        DebugRuntime("browser", "Web", listOf(".html"), listOf("browser", "browserInput", "browserViewport"))
    private val legacy = adaptive.copy(features = listOf("browser", "browserInput"))
    private val running = DebugSnapshot("running", "browser", "index.html")
    private val phone = BrowserViewport(393, 852)
    private val frame = running.copy(viewportWidth = phone.width, viewportHeight = phone.height)

    @Test fun fitRemainsWithinTheGuestBudget() {
        assertEquals(phone, BrowserViewport.fit(393, 852))
        assertEquals(BrowserViewport(160, 4096), BrowserViewport.fit(0, 16_384))
        assertEquals(BrowserViewport(2896, 2896), BrowserViewport.fit(4096, 4096))
        assertThrows(IllegalArgumentException::class.java) { BrowserViewport(4096, 2049) }
        assertThrows(IllegalArgumentException::class.java) { BrowserViewport(159, 2048) }
        assertNull(running.copy(viewportWidth = -1, viewportHeight = 720).viewport)
        assertNull(running.copy(viewportWidth = 390).viewport)
        assertEquals(BrowserViewport.legacy, running.viewport)
    }

    @Test fun launchAndResizeRequireHostAndGuestSupport() {
        val launch = DebugRequest(DebugAction.START, adaptive, "index.html", viewport = phone)
        assertEquals(
            "393",
            launch
                .payload("id", 1)
                .getValue("width")
                .jsonPrimitive.content,
        )
        assertThrows(IllegalArgumentException::class.java) { DebugRequest(DebugAction.START, legacy, "index.html", viewport = phone) }
        val resize = DebugRequest(DebugAction.BROWSER_INPUT, input = BrowserInput.Resize(phone))
        assertTrue(resize.allowed(frame, listOf(adaptive)))
        assertFalse(resize.allowed(running, listOf(adaptive)))
        assertFalse(resize.allowed(frame, listOf(legacy)))
        assertFalse(resize.allowed(frame.copy(state = "paused"), listOf(adaptive)))
        val payload = resize.payload("id", 2)
        assertEquals("resize", payload.getValue("operation").jsonPrimitive.content)
        assertEquals("852", payload.getValue("height").jsonPrimitive.content)
    }

    @Test fun clicksAndSwipesAreBoundToDisplayedDimensions() {
        val click = DebugRequest(DebugAction.CLICK, x = 392, y = 851, viewport = phone)
        val scroll = DebugRequest(DebugAction.BROWSER_INPUT, input = BrowserInput.Scroll(391, 832, 0, 320, phone))
        for (request in listOf(click, scroll)) {
            assertTrue(request.allowed(frame, listOf(adaptive)))
            assertFalse(request.allowed(running, listOf(adaptive)))
            assertFalse(request.allowed(frame.copy(viewportWidth = 420), listOf(adaptive)))
            assertFalse("width" in request.payload("id", 1))
        }
        assertThrows(IllegalArgumentException::class.java) { DebugRequest(DebugAction.CLICK, x = 393, y = 0, viewport = phone) }
        assertThrows(IllegalArgumentException::class.java) { BrowserInput.Scroll(0, 852, 0, 320, phone) }
    }
}
