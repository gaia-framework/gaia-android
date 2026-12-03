package com.gaiaframework.gaia

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.feature.chats.ChatsScreen
import com.gaiaframework.gaia.feature.chats.LocalComputerPicker
import com.gaiaframework.gaia.feature.chats.LocalConversationSubagents
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/** Real native chat/repositories over HTTP; no installed credentials or provider calls. */
class NativeRunRecoveryAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cancelledPausedRunSettlesAfterLostTerminalStreamWithoutManualRecovery() {
        MockWebServer().use { server ->
            val phase = AtomicInteger(0)
            val cancellations = AtomicInteger(0)
            val otherWrites = AtomicInteger(0)
            val conversation = """{"id":"chat","title":"Recovery fixture","model":"fixture"}"""
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val path = request.requestUrl!!.encodedPath
                        val status = if (phase.get() == 2) "cancelled" else "running"
                        val detail = if (phase.get() == 0) "waiting_for_recovery" else "cancelling"
                        val body =
                            when (path) {
                                "/session" ->
                                    JSONObject()
                                        .put("apiBaseUrl", "http://127.0.0.1:${server.port}/api/v1/")
                                        .put("accessToken", "fixture-only")
                                        .put("expiresAt", Instant.now().plusSeconds(3600).toString())
                                        .toString()
                                "/api/v1/conversations" -> """{"conversations":[$conversation]}"""
                                "/api/v1/conversations/chat" -> conversation
                                "/api/v1/conversations/chat/messages" -> """{"messages":[]}"""
                                "/api/v1/conversations/chat/read" -> "{}"
                                "/api/v1/runs" -> """{"runs":[]}"""
                                "/api/v1/runs/run" -> """{"id":"run","conversationId":"chat","status":"$status","statusDetail":"$detail"}"""
                                "/api/v1/runs/run/recovery" ->
                                    """{"runId":"run","conversationId":"chat","status":"$status",
                            "statusDetail":"$detail","latestSequence":2,
                            "partialMessage":{"contentItems":[
                            {"type":"text","contentItemId":"partial-text","text":"Saved partial result"}]}}"""
                                "/api/v1/runs/run/cancel" -> {
                                    cancellations.incrementAndGet()
                                    phase.set(1)
                                    """{"runId":"run","status":"cancelling"}"""
                                }
                                "/api/v1/runs/run/events" -> return MockResponse()
                                    .setHeader(
                                        "Content-Type",
                                        "text/event-stream",
                                    ).setBody("")
                                else -> {
                                    if (request.method != "GET") otherWrites.incrementAndGet()
                                    "{}"
                                }
                            }
                        return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                    }
                }
            server.start()
            val fixture =
                runBlocking {
                    NativeImageLiveFixture.create(
                        InstrumentationRegistry.getInstrumentation().targetContext,
                        "http://127.0.0.1:${server.port}",
                        "fixture",
                        emptyList(),
                    )
                }
            val store = ViewModelStore()
            val model = compose.runOnIdle { fixture.viewModel().also { store.put("recovery", it) } }
            val subagents = compose.runOnIdle { fixture.subagentsViewModel().also { store.put("subagents", it) } }
            val computers = compose.runOnIdle { fixture.computerPickerViewModel().also { store.put("computers", it) } }
            try {
                compose.setContent {
                    GaiaTheme {
                        CompositionLocalProvider(
                            LocalConversationSubagents provides subagents,
                            LocalComputerPicker provides computers,
                        ) {
                            ChatsScreen(initialRoute = "chat/chat?runId=run", viewModel = model)
                        }
                    }
                }
                compose.waitUntil(15_000) { model.state.value.executionPause != null }
                compose.onNodeWithContentDescription("Stop response").performClick()
                compose.waitUntil(15_000) { model.state.value.approvalRecoveryRequired }
                compose.onNodeWithText("Recover run status").assertIsDisplayed()
                phase.set(2)
                compose.waitUntil(15_000) { model.state.value.activeRunId == null && !model.state.value.approvalRecoveryRequired }
                assertEquals(1, model.state.value.streamedContent.size)
                compose.onNodeWithText("Saved partial result").assertIsDisplayed()
                compose.onNodeWithText("Message GAIA").performTextInput("Unsent draft")
                compose.onNodeWithContentDescription("Send message").assertIsEnabled()
                assertEquals(1, cancellations.get())
                assertEquals(0, otherWrites.get())
                assertTrue(model.state.value.errorMessage == null)
            } finally {
                compose.runOnIdle { store.clear() }
                fixture.close()
            }
        }
    }
}
