package com.gaiaframework.code

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DebuggerTest {
    @Test fun launchUsesStructuredRequestsAndDeduplicatesBreakpoints() {
        val request = DebugRequest(DebugAction.START, DebugRuntime.NODE, "src/main.mjs", listOf(5, 2, 5))
        val body = request.payload("lease", 4)
        assertEquals(setOf("op", "id", "sequence", "action", "runtime", "path", "lines"), body.keys)
        assertEquals("debug", body.getValue("op").jsonPrimitive.content)
        assertEquals("node", body.getValue("runtime").jsonPrimitive.content)
        assertEquals(listOf("2", "5"), body.getValue("lines").jsonArray.map { it.jsonPrimitive.content })
        assertEquals(4, DebugRequest(DebugAction.NEXT).payload("lease", 5).size)
        assertTrue(
            DebugRequest(DebugAction.BREAKPOINTS)
                .payload("lease", 6)
                .getValue("lines")
                .jsonArray
                .isEmpty(),
        )
    }

    @Test fun invalidScriptsAndOutOfRangeBreakpointsAreRejected() {
        val runtime = DebugRuntime.PYTHON
        assertTrue(runtime.valid("src/main.py"))
        assertTrue(runtime.valid("src/main example.py"))
        listOf("/main.py", "folder/../a.py", "a.py\n", "x.js", ".git/a.py", ".env.py").forEach { assertFalse(runtime.valid(it)) }
        listOf(listOf(0), listOf(1000001), (1..65).toList()).forEach { lines ->
            assertThrows(IllegalArgumentException::class.java) { DebugRequest(DebugAction.BREAKPOINTS, lines = lines) }
        }
        assertThrows(IllegalArgumentException::class.java) { DebugRequest(DebugAction.CONTINUE, path = "run") }
    }

    @Test fun stateGatesSteppingAndPausing() {
        val paused =
            Json.decodeFromString<DebugSnapshot>(
                """{"state":"paused","runtime":"python","path":"debug.py","line":3,"reason":"step",
                "frames":[{"name":"main","path":"debug.py","line":3}],"variables":[{"name":"x","value":"7"}]}""",
            )
        val running = paused.copy(state = "running", line = null)
        assertEquals("7", paused.variables.single().value)
        assertEquals(3, paused.frames.single().line)
        listOf(DebugAction.STEP_IN, DebugAction.STEP_OUT, DebugAction.NEXT, DebugAction.CONTINUE).forEach {
            assertTrue(it.available(paused))
            assertFalse(it.available(running))
        }
        assertTrue(DebugAction.PAUSE.available(running))
        assertFalse(DebugAction.PAUSE.available(paused))
        assertFalse(DebugAction.START.available(running))
        assertTrue(DebugAction.START.available(paused.copy(state = "ended")))
    }
}
