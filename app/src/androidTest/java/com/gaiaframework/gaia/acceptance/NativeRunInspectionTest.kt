package com.gaiaframework.gaia

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.feature.chats.ChatsScreen
import com.gaiaframework.gaia.feature.chats.LocalComputerPicker
import com.gaiaframework.gaia.feature.chats.LocalConversationSubagents
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/** Defaults to isolated HTTP fixtures. A reversed synthetic acceptance bridge can run the same checks against a real backend. */
class NativeRunInspectionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun inspectTeamRunFromConversation() {
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("teamInspectionBridge")
        if (bridge != null) {
            verify(bridge, requireNotNull(arguments.getString("teamInspectionConversation")), team = true)
        } else {
            MockWebServer().use { server ->
                server.dispatcher = InspectorDispatcher(server, team = true)
                server.start()
                verify("http://127.0.0.1:${server.port}", "chat", team = true)
            }
        }
    }

    @Test
    fun inspectAnswerTimingTreeAndFeedback() {
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("runInspectionBridge")
        if (bridge != null) {
            verify(bridge, arguments.getString("runInspectionConversation"))
        } else {
            MockWebServer().use { server ->
                val fixture = InspectorDispatcher(server)
                server.dispatcher = fixture
                server.start()
                verify("http://127.0.0.1:${server.port}", "chat")
                assertEquals(1, fixture.feedback.get())
            }
        }
    }

    private fun verify(
        bridge: String,
        conversation: String?,
        team: Boolean = false,
    ) {
        val fixture =
            runBlocking {
                val context = InstrumentationRegistry.getInstrumentation().targetContext
                NativeImageLiveFixture.create(context, bridge, "openai/gpt-5.4-mini", emptyList(), inspectRuns = true).also {
                    val settings = it.dependencies.settings
                    settings.update(settings.settings.first().copy(providerStreamingEnabled = false))
                }
            }
        val store = ViewModelStore()
        val model = compose.runOnIdle { fixture.viewModel().also { store.put("chat", it) } }
        val subagents = compose.runOnIdle { fixture.subagentsViewModel().also { store.put("subagents", it) } }
        val computers = compose.runOnIdle { fixture.computerPickerViewModel().also { store.put("computers", it) } }
        try {
            compose.setContent {
                GaiaTheme {
                    CompositionLocalProvider(
                        LocalConversationSubagents provides subagents,
                        LocalComputerPicker provides computers,
                    ) {
                        ChatsScreen(initialRoute = "chat/${conversation ?: "new"}", viewModel = model)
                    }
                }
            }
            if (team) {
                val checks = TeamInspectionChecks(compose)
                checks.verify()
                runBlocking { checks.verifyExport(requireNotNull(fixture.dependencies.inspection), requireNotNull(conversation)) }
                return
            }
            if (conversation == null) {
                compose.waitUntil(20_000) {
                    !model.state.value.isLoading &&
                        model.state.value.imageCatalog.chatModels
                            .isNotEmpty()
                }
                compose.onNodeWithText("Message GAIA").performTextInput("Name one primary color.")
                compose.onNodeWithContentDescription("Send message").performClick()
                if (InstrumentationRegistry.getArguments().getString("runInspectionApproval") == "synthetic_check") {
                    compose.waitUntil(20_000) { model.state.value.pendingApproval != null }
                    assertEquals(
                        "Approve synthetic_check with arguments {}",
                        model.state.value.pendingApproval
                            ?.summary,
                    )
                    compose.onNodeWithText("Approve").performScrollTo().performClick()
                }
            }
            val actions = compose.onAllNodesWithContentDescription("Inspect run")
            compose.waitUntil(30_000) { actions.fetchSemanticsNodes().isNotEmpty() && model.state.value.activeRunId == null }
            actions.onLast().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Elapsed").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Run inspector").assertIsDisplayed()
            val expand = compose.onAllNodesWithContentDescription("Expand inspector")
            if (expand.fetchSemanticsNodes().isNotEmpty()) expand[0].performClick()
            compose.waitForIdle()
            if (conversation == null || conversation == "chat") {
                compose.onNodeWithText("No").performScrollTo().performClick()
                compose.onNodeWithText("Too slow").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithText("Feedback saved.").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("No").assertIsSelected()
            }
            val list = compose.onNodeWithTag("inspection-details")
            list.performScrollToNode(hasText("Execution timing"))
            compose.onNodeWithText("Execution timing").performClick()
            compose.waitForIdle()
            list.performScrollToNode(hasText("Execution tree"))
            compose.onNodeWithText("Execution tree").performClick()
            list.performScrollToNode(hasText("Combined usage"))
            compose.onNodeWithText("Combined usage").assertIsDisplayed()
            if (InstrumentationRegistry.getArguments().getString("runInspectionExport") == "true") verifyExport()
            compose.onNodeWithContentDescription("Refresh run").performClick()
            compose.onNodeWithContentDescription("Close inspector").performClick()
            if (conversation == "chat" || InstrumentationRegistry.getArguments().getString("inspectConversation") == "true") {
                verifyConversation(fixture = conversation == "chat")
            }
        } finally {
            compose.runOnIdle { store.clear() }
            fixture.close()
        }
    }

    private fun verifyConversation(fixture: Boolean) {
        compose.onNodeWithContentDescription("Inspect conversation").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("conversation-turns").fetchSemanticsNodes().isNotEmpty() }
        val expand = compose.onAllNodesWithContentDescription("Expand inspector")
        if (expand.fetchSemanticsNodes().isNotEmpty()) expand[0].performClick()
        compose.waitForIdle()

        val turns = compose.onNodeWithTag("conversation-turns")
        if (fixture) {
            turns.performScrollToNode(hasText("Older"))
            compose.onNodeWithText("Older").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Page 2").fetchSemanticsNodes().isNotEmpty() }
            turns.performScrollToNode(hasText("Older model"))
            compose.onNodeWithText("Older model").assertIsDisplayed()
            turns.performScrollToNode(hasText("Newer"))
            compose.onNodeWithText("Newer").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Page 1").fetchSemanticsNodes().isNotEmpty() }
            turns.performScrollToNode(hasText("Recent model"))
            compose.onNodeWithText("Recent model").assertIsDisplayed()
        }
        turns.performScrollToNode(hasText("Tokens in", substring = true))
        compose.onAllNodesWithText("Tokens in", substring = true)[0].performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Elapsed").fetchSemanticsNodes().isNotEmpty() }
        val wide = compose.onAllNodesWithTag("inspection-summary").fetchSemanticsNodes().isNotEmpty()
        val summary = compose.onNodeWithTag(if (wide) "inspection-summary" else "inspection-details")
        summary.performScrollToNode(hasText("Versions"))
        compose.onNodeWithText("Versions").assertIsDisplayed().performClick()

        // Expanding a section can insert a lazy item below the visible edge on a compact display.
        val hint = "Revision identifiers for this run."
        summary.performScrollToNode(hasText(hint))
        compose.waitUntil(5_000) { compose.onNodeWithText(hint).isDisplayed() }
        compose.onNodeWithText(hint).assertIsDisplayed()
        if (fixture) {
            summary.performScrollToNode(hasText("1.2.3"))
            compose.onNodeWithText("1.2.3").assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("Back to conversation").performClick()
        compose.onNodeWithContentDescription("Refresh conversation").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close inspector").performClick()
    }

    private fun verifyExport() {
        // The operator chooses a destination in Android's picker on the disposable acceptance device.
        val list = compose.onNodeWithTag("inspection-details")
        if (compose.onAllNodesWithText("Export evaluation sample").fetchSemanticsNodes().isEmpty()) {
            list.performScrollToNode(hasText("Export evaluation sample"))
        }
        compose.onNodeWithText("Export evaluation sample").performScrollTo().performClick()
        compose.waitUntil(60_000) {
            compose.onAllNodesWithText("Evaluation sample saved.").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }
}

internal class InspectorDispatcher(
    private val server: MockWebServer,
    private val team: Boolean = false,
) : Dispatcher() {
    val feedback = AtomicInteger()
    private val conversation = """{"id":"chat","title":"Synthetic","model":"openai/gpt-5.4-mini"}"""

    private fun page(before: String?): String {
        val model = if (before == "run") "Older model" else "Recent model"
        val cursor = if (before == null) ""","nextBefore":"run"""" else ""
        return """
            {"conversationId":"chat","turns":[{"runId":"run","status":"completed","createdAt":"2026-01-01T01:00:00Z",
            "model":"$model","usage":{"inputTokens":42},"toolCalls":1,"childRuns":0,"versions":{"release":"1.2.3"}}],
            "usage":{"reservations":1,"inputTokens":42,"estimatedCostMicroUnits":12},"models":[],"childUsage":{},
            "toolCalls":1,"childRuns":0,"modelSwitches":0,"partial":false$cursor}
            """.trimIndent()
    }

    override fun dispatch(request: RecordedRequest): MockResponse {
        val body =
            when (request.requestUrl!!.encodedPath) {
                "/session" ->
                    JSONObject()
                        .put("apiBaseUrl", "http://127.0.0.1:${server.port}/api/v1/")
                        .put("accessToken", "fixture-only")
                        .put("expiresAt", Instant.now().plusSeconds(3600).toString())
                        .toString()
                "/api/v1/conversations" -> """{"conversations":[$conversation]}"""
                "/api/v1/conversations/chat" -> conversation
                "/api/v1/conversations/chat/messages" ->
                    """[{"id":"result","role":"assistant","content":[{"type":"text","text":"Blue"}],"sequence":1}]"""
                "/api/v1/runs" ->
                    """{"runs":[{"id":"run","conversationId":"chat","status":"completed","resultMessageId":"result"}]}"""
                "/api/v1/runs/experience/config" ->
                    """{"inspectionEnabled":true,"conversationInspectionEnabled":true,"sampleRate":0}"""
                "/api/v1/runs/conversations/chat/inspection" ->
                    if (team) TeamInspectionFixture.page else page(request.requestUrl?.queryParameter("before"))
                "/api/v1/runs/run/inspection/sample" -> TeamInspectionFixture.sample
                "/api/v1/runs/first/inspection" -> TeamInspectionFixture.firstChild
                "/api/v1/runs/run/inspection" ->
                    if (team) {
                        TeamInspectionFixture.parent
                    } else {
                        """
                        {"runId":"run","status":"completed","createdAt":"2026-01-01T01:00:00Z","completedAt":"2026-01-01T01:00:01Z",
                        "usage":{},"gaps":[],"timeline":[],"feedbackEnabled":true,"context":{},"versions":{"release":"1.2.3"},
                        "diagnostics":{"operations":[{"kind":"attempt","status":"returned","durationMs":140,"at":"2026-01-01T01:00:00Z"}]},
                        "tree":{"nodes":[],"usage":{},"partial":true}}
                        """.trimIndent()
                    }
                "/api/v1/runs/run/feedback" -> {
                    val payload = JSONObject(request.body.readUtf8())
                    if (payload.getString("rating") == "negative" && payload.getString("reason") == "slow") feedback.incrementAndGet()
                    """{"ok":true}"""
                }
                else -> "{}"
            }
        return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
    }
}
