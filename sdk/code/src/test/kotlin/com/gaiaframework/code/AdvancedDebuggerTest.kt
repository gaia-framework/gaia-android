package com.gaiaframework.code

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedDebuggerTest {
    private val runtime =
        DebugRuntime(
            "typescript",
            "TypeScript",
            listOf(".ts", ".tsx"),
            listOf("threads", "conditional", "browser", "watches", "variables", "exceptions"),
            listOf("run", "test"),
        )
    private val catalog = listOf(runtime)
    private val snapshot =
        Json.decodeFromString<DebugSnapshot>(
            """{"state":"paused","runtime":"typescript","path":"app.tsx",
          "frames":[{"id":0,"name":"App","path":"app.tsx","line":5}],
          "threads":[{"id":2,"name":"UI"}],"threadId":2,"frameId":0,
          "variables":[{"name":"cart","reference":9,"value":"Object"}],
          "expanded":[{"name":"total","value":"5"}],
          "watches":[{"name":"cart.total","value":"5"}],
          "exception":"Error","breakOnExceptions":true,"page":"Hello","points":[{"path":"src/store.ts","line":9,"condition":"count == 3"}]}""",
        )

    @Test fun projectLaunchSeparatesEntryAndBreakpointSource() {
        val browser = DebugRuntime("browser", "Browser", listOf(".html"))
        val dotnet = DebugRuntime("dotnet-release", ".NET", listOf(".csproj", ".dll"))
        val web = DebugRequest(DebugAction.START, browser, "index.html", listOf(4), breakpointPath = "src/App.tsx")
        val app = DebugRequest(DebugAction.START, dotnet, "Test/App.csproj", listOf(2), breakpointPath = "Test/Main.cs")
        assertEquals(
            "src/App.tsx",
            web
                .payload("lease", 1)
                .getValue("breakpointPath")
                .jsonPrimitive.content,
        )
        assertEquals(
            "Test/Main.cs",
            app
                .payload("lease", 2)
                .getValue("breakpointPath")
                .jsonPrimitive.content,
        )
        assertFalse(DebugRequest(DebugAction.START, browser, "index.html").payload("lease", 3).containsKey("breakpointPath"))
        assertTrue(dotnet.validSource("build/App.dll", "Program.cs"))
        for (path in listOf("../App.tsx", "/root.tsx", ".env.js", "App.cs")) {
            assertThrows(IllegalArgumentException::class.java) {
                DebugRequest(DebugAction.START, browser, "index.html", listOf(1), breakpointPath = path)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            DebugRequest(DebugAction.STOP, breakpointPath = "src/App.tsx")
        }
    }

    @Test fun selectedFrameResolvesTheCurrentFileAndLine() {
        val entry = DebugSnapshot("paused", "browser", "index.html")
        val frames = listOf(DebugFrame("event", "src/App.tsx", 7, 2), DebugFrame("main", "src/Main.tsx", 4, 3))
        val selected = entry.copy(frames = frames, frameId = 3)
        assertEquals("src/Main.tsx", selected.sourcePath)
        assertEquals(4, selected.sourceLine)
        assertEquals(7, selected.copy(frameId = null).sourceLine)
        val mixed = entry.copy(frames = listOf(frames.first(), frames.last().copy(id = null)))
        assertEquals(7, mixed.sourceLine)
        assertEquals(null, selected.copy(frames = listOf(DebugFrame("system", "/external.js", 9, 3))).sourceLine)
    }

    @Test fun launchUsesAdvertisedExtensionsAndModes() {
        val request = DebugRequest(DebugAction.START, runtime, "app.tsx", mode = "test")
        assertTrue(request.allowed(null, catalog))
        assertFalse(request.allowed(null, emptyList()))
        assertFalse(request.allowed(null, null))
        assertEquals(
            "test",
            request
                .payload("lease", 2)
                .getValue("mode")
                .jsonPrimitive.content,
        )
        assertThrows(IllegalArgumentException::class.java) { DebugRequest(DebugAction.START, runtime, "secret.pem") }
        assertThrows(IllegalArgumentException::class.java) { DebugRequest(DebugAction.START, runtime, "app.ts", mode = "attach") }
        assertFalse(runtime.valid("src/.env.ts"))
    }

    @Test fun conditionalLaunchAndExceptionStateComeFromTheHost() {
        assertTrue(snapshot.breakOnExceptions)
        assertEquals("Hello", snapshot.page)
        val conditions = mapOf(5 to "n == 3")
        val request = DebugRequest(DebugAction.START, runtime, "app.tsx", listOf(5), conditions = conditions)
        assertTrue(request.allowed(null, catalog))
        assertEquals(
            "n == 3",
            request
                .payload("lease", 0)
                .getValue("conditions")
                .jsonArray
                .single()
                .jsonPrimitive.content,
        )
        assertThrows(IllegalArgumentException::class.java) {
            DebugRequest(DebugAction.START, DebugRuntime.NODE, "app.js", listOf(5), conditions = conditions)
        }
    }

    @Test fun conditionsStayAttachedToTheirOwnLinesAndFiles() {
        val request =
            DebugRequest(
                DebugAction.BREAKPOINTS,
                path = "src/store.ts",
                lines = listOf(9, 2, 9),
                conditions = mapOf(9 to "count == 3"),
            )
        val json = request.payload("lease", 3)
        assertEquals(listOf("", "count == 3"), json.getValue("conditions").jsonArray.map { it.jsonPrimitive.content })
        assertTrue(request.allowed(snapshot, catalog))
        assertFalse(request.allowed(snapshot, listOf(runtime.copy(features = emptyList()))))
        assertThrows(IllegalArgumentException::class.java) { DebugRequest(DebugAction.BREAKPOINTS, path = "../outside.ts") }
        listOf("x()", "x = 1", "x == 1 || true", "x == 1\n").forEach { assertFalse(DebugRequest.validCondition(it)) }
        assertEquals("count == 3", snapshot.points?.single()?.condition)
    }

    @Test fun restrictSelectionToCurrentAdapterAndSnapshot() {
        val choices =
            listOf(
                DebugRequest(DebugAction.FRAME, frameId = 0),
                DebugRequest(DebugAction.THREAD, threadId = 2),
                DebugRequest(DebugAction.EXPAND, reference = 9),
                DebugRequest(DebugAction.WATCH, expression = "cart.total"),
                DebugRequest(DebugAction.EXCEPTIONS, enabled = true),
                DebugRequest(DebugAction.CAPTURE),
                DebugRequest(DebugAction.RESTART),
            )
        choices.forEach {
            assertTrue(it.allowed(snapshot, catalog))
            assertTrue(it.payload("lease", 3).size >= 4)
        }
        assertFalse(DebugRequest(DebugAction.EXPAND, reference = 8).allowed(snapshot, catalog))
        assertFalse(DebugRequest(DebugAction.THREAD, threadId = 3).allowed(snapshot, catalog))
        assertFalse(DebugRequest(DebugAction.FRAME, frameId = 4).allowed(snapshot, catalog))
        listOf("cart.total()", "a.b = 0", "a..b", "x; y").forEach { assertFalse(DebugRequest.validWatch(it)) }
        assertEquals("5", snapshot.expanded.single().value)
        assertEquals("cart.total", snapshot.watches.single().name)
    }

    @Test fun browserClickRequiresRunningBrowserAndInBoundsPixel() {
        val click = DebugRequest(DebugAction.CLICK, x = 1279, y = 719)
        val running = snapshot.copy(state = "running")
        assertFalse(click.allowed(snapshot, catalog))
        assertTrue(click.allowed(running, catalog))
        assertFalse(click.allowed(running, listOf(runtime.copy(features = emptyList()))))
        assertThrows(IllegalArgumentException::class.java) { DebugRequest(DebugAction.CLICK, x = 1280, y = 720) }
    }
}
