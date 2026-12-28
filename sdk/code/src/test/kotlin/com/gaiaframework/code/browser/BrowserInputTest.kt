package com.gaiaframework.code

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserInputTest {
    private val runtime = DebugRuntime("browser", "Chromium", listOf(".html"), listOf("browser", "browserInput"))
    private val active = DebugSnapshot("running", "browser", "index.html")

    private fun request(input: BrowserInput) = DebugRequest(DebugAction.BROWSER_INPUT, input = input)

    @Test fun onlyCurrentRunningBrowserAcceptsInput() {
        val key = request(BrowserInput.Key("Enter"))
        val adapters = listOf(runtime)
        assertTrue(key.allowed(active, adapters))
        assertFalse(key.allowed(active.copy(state = "paused"), adapters))
        assertFalse(key.allowed(active.copy(browserInput = false), adapters))
        assertFalse(key.allowed(active.copy(runtime = "node"), adapters))
        assertFalse(key.allowed(active, listOf(runtime.copy(features = listOf("browser")))))
        assertFalse(key.allowed(active, null))
        assertThrows(IllegalArgumentException::class.java) { DebugRequest(DebugAction.BROWSER_INPUT) }
        assertThrows(IllegalArgumentException::class.java) { DebugRequest(DebugAction.STOP, input = BrowserInput.Reload) }
    }

    @Test fun typedCommandsBindTheOriginalLeaseAndSequence() {
        val input = BrowserInput.Text("a test note 📝")
        assertFalse(input.toString().contains("test note"))
        val text = request(input).payload("lease", 12)
        assertEquals("lease", text.getValue("id").jsonPrimitive.content)
        assertEquals("12", text.getValue("sequence").jsonPrimitive.content)
        assertEquals("browserInput", text.getValue("action").jsonPrimitive.content)
        assertEquals("text", text.getValue("operation").jsonPrimitive.content)
        assertEquals("a test note 📝", text.getValue("text").jsonPrimitive.content)
        val scroll = request(BrowserInput.Scroll(10, 20, -3, 4)).payload("lease", 13)
        assertEquals("-3", scroll.getValue("deltaX").jsonPrimitive.content)
        assertEquals("4", scroll.getValue("deltaY").jsonPrimitive.content)
        assertFalse(scroll.containsKey("text"))
        assertEquals(
            "Shift+Tab",
            request(BrowserInput.Key("Shift+Tab"))
                .payload("lease", 14)
                .getValue("key")
                .jsonPrimitive.content,
        )
        assertEquals(
            listOf("back", "forward", "reload"),
            listOf(BrowserInput.Back, BrowserInput.Forward, BrowserInput.Reload).map {
                request(it)
                    .payload("lease", 15)
                    .getValue("operation")
                    .jsonPrimitive.content
            },
        )
    }

    @Test fun rejectsInvalidKeysTextAndViewportValues() {
        listOf("", "a\nb", "x".repeat(1025), "\uD800").forEach { text ->
            assertThrows(IllegalArgumentException::class.java) { BrowserInput.Text(text) }
        }
        assertThrows(IllegalArgumentException::class.java) { BrowserInput.Key("F12") }
        assertThrows(IllegalArgumentException::class.java) { BrowserInput.Scroll(-1, 0, 1, 2) }
        assertThrows(IllegalArgumentException::class.java) { BrowserInput.Scroll(1, 720, 1, 2) }
        assertThrows(IllegalArgumentException::class.java) { BrowserInput.Scroll(1, 2, 1201, 0) }
        assertThrows(IllegalArgumentException::class.java) { BrowserInput.Scroll(1, 2, 0, 0) }
    }
}
