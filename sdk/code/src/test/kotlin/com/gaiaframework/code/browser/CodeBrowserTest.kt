package com.gaiaframework.code.browser

import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeRoutineRef
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTarget
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeBrowserTest {
    private val task = CodeSession("task 1", "QA", "test", "main", "Docker", "Mini", "running", 9L, "now", targetId = "repo")
    private val reviewed = task.copy(state = "review", review = CodeReview("r", ""))
    private val access =
        CodeCapabilities(
            enabled = true,
            canReview = true,
            version = 1,
            browserSessions = true,
            interactive = true,
            targets = listOf(CodeTarget("repo", "test", "main", "Docker", interactive = true)),
        )
    private val page =
        """{"id":"tab","targetId":"repo","kind":"workspace","label":"Workspace","address":"index.html",
            "width":380,"height":620,"controller":"human","version":7,
            "actions":["navigate","newTab","click","key","text","scroll","resize","release","close","selectTab","closeTab"],
            "tabs":[{"id":"first","title":"Test","active":true}],"agentAllowed":true}"""

    @Test
    fun permissionTargetAndOwnershipGateInputs() =
        runTest {
            var calls = 0
            val browser =
                CodeClient { _, _ ->
                    calls++
                    CodeReply(200, page.replace("human", "agent"))
                }.browser
            for (disabled in listOf(
                access.copy(browserSessions = false),
                access.copy(interactive = false),
                access.copy(canReview = false),
                access.copy(targets = emptyList()),
            )) {
                check(runCatching { browser.list(task, disabled) }.isFailure)
            }
            val routine = task.copy(routine = CodeRoutineRef("demo", "Daily", "manual", "rev"))
            check(runCatching { browser.list(routine, access) }.isFailure)
            assertEquals(0, calls)
            val session = Json.decodeFromString<BrowserSession>(page)
            val observing = browser.read(task, access, session)
            for (action in listOf(BrowserCommand.click(1, 2), BrowserCommand.release, BrowserCommand.text("word"))) {
                check(runCatching { browser.send(task, access, observing, action) }.isFailure)
            }
            for (invalid in listOf(BrowserCommand.click(500, 20), BrowserCommand.tab("other", false), BrowserCommand.key("invalid"))) {
                check(runCatching { browser.send(task, access, session, invalid) }.isFailure)
            }
            assertEquals(1, calls)
        }

    @Test
    fun onlyNewWorkspaceSnapshotsNeedTheCurrentReview() =
        runTest {
            val viewport = BrowserViewport(380, 620)
            val workspace = BrowserTarget("repo", "Workspace", "workspace")
            val privateSite = BrowserTarget("private", "Site", "private", listOf("https://example.org"))
            val chrome = BrowserTarget("chrome", "Chrome", "chrome")
            var requests = 0
            val browser =
                CodeClient { _, json ->
                    val command = Json.parseToJsonElement(requireNotNull(json)).jsonObject
                    val target = command["targetId"]?.jsonPrimitive?.content
                    requests++
                    CodeReply(200, if (target == null) page else page.replace("workspace", target).replace("repo", target))
                }.browser

            for (unready in listOf(task, reviewed.copy(state = "running"), task.copy(state = "review"), reviewed.copy(state = "failed"))) {
                val result = runCatching { browser.open(unready, access, workspace, "index.html", viewport) }
                assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            }
            assertEquals(0, requests)

            browser.open(task, access, privateSite, "https://example.org", viewport)
            browser.open(task, access, chrome, null, viewport)
            browser.read(task, access, Json.decodeFromString<BrowserSession>(page))
            assertEquals(3, requests)
        }

    @Test
    fun versionedCommandsAreBoundToThePairedTask() =
        runTest {
            val sent = mutableListOf<String>()
            val browser =
                CodeClient { path, json ->
                    assertEquals("code/sessions/task%201/browser", path)
                    val data = Json.parseToJsonElement(requireNotNull(json)).jsonObject
                    val op = data.getValue("op").jsonPrimitive.content
                    sent.add(op)
                    if (op == "open") {
                        assertEquals("index.html", data.getValue("address").jsonPrimitive.content)
                    } else {
                        assertEquals("7", data.getValue("version").jsonPrimitive.content)
                        assertEquals("tab", data.getValue("id").jsonPrimitive.content)
                    }
                    when (op) {
                        "text" -> CodeReply(409, "{}")
                        "close" -> CodeReply(200, """{"closed":true}""")
                        else -> CodeReply(200, page)
                    }
                }.browser
            val target = BrowserTarget("repo", "Workspace", "workspace")
            val state = browser.open(reviewed, access, target, "index.html", BrowserViewport(380, 620))
            browser.send(task, access, state, BrowserCommand.click(50, 51))
            val error = runCatching { browser.send(task, access, state, BrowserCommand.text("test")) }.exceptionOrNull()
            assertTrue(error is CodeFailure && error.conflict)
            assertEquals(null, browser.send(task, access, state, BrowserCommand.close))
            assertEquals(listOf("open", "click", "text", "close"), sent)
        }

    @Test
    fun chromeUsersCanOnlySelectExplicitlySharedTabs() =
        runTest {
            fun group(guide: Boolean) =
                """{"id":"shared","targetId":"chrome","kind":"chrome","label":"Chrome","address":"Shared site",
                "width":380,"height":620,"controller":"human","version":7,
                "actions":["newTab","closeTab","navigate","selectTab","close"],
                "tabs":[{"id":"first","title":"Test","active":${!guide}},{"id":"guide","title":"Guide","active":$guide}]}"""

            val first = Json.decodeFromString<BrowserSession>(group(false))
            val sent = mutableListOf<String>()
            val browser =
                CodeClient { _, json ->
                    val command = Json.parseToJsonElement(requireNotNull(json)).jsonObject
                    assertEquals("selectTab", command.getValue("op").jsonPrimitive.content)
                    sent.add(command.getValue("tabId").jsonPrimitive.content)
                    CodeReply(200, group(true))
                }.browser

            assertFalse(first.allows("closeTab"))
            assertFalse(first.allows("newTab"))
            assertFalse(first.allows("navigate"))
            check(runCatching { browser.send(task, access, first, BrowserCommand.tab("guide", true)) }.isFailure)
            check(runCatching { browser.send(task, access, first, BrowserCommand.tab("unshared", false)) }.isFailure)
            val result = browser.send(task, access, first, BrowserCommand.tab("guide", false))
            assertEquals("guide", result?.activeTab?.id)
            assertEquals(listOf("guide"), sent)
        }

    @Test
    fun pickerOffersOnlyAllowedOriginsAndSavedRelativePaths() {
        val site = BrowserTarget("test", "Demo", "private", listOf("https://app.example.org"))
        assertTrue(site.accepts("https://APP.EXAMPLE.ORG:443/hello?a=1"))
        assertFalse(site.accepts("http://app.example.org/test"))
        assertFalse(site.accepts("https://app.example.org:8443/test"))
        assertFalse(site.accepts("https://example.org"))
        assertFalse(site.copy(origins = listOf("http://app.example.org")).accepts("http://app.example.org"))
        assertFalse(site.accepts("https://app.example.org/" + "a".repeat(2048)))
        assertFalse(site.copy(kind = "chrome", origins = emptyList()).accepts("https://app.example.org"))
        val file = BrowserTarget("file", "Saved page", "workspace")
        assertTrue(file.accepts("demo/index.html"))
        assertTrue(file.accepts("demo/entry.tsx"))
        assertFalse(file.accepts("demo/settings.json"))
        assertFalse(file.accepts("demo/../index.html"))
        assertFalse(file.accepts("/index.html"))
        assertFalse(file.accepts("https://app.example.org"))
    }
}
