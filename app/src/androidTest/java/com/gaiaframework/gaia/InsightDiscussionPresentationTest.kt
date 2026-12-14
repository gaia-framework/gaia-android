package com.gaiaframework.gaia

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.feature.insights.InsightDestination
import com.gaiaframework.gaia.feature.insights.InsightsScreen
import com.gaiaframework.gaia.feature.insights.InsightsViewModel
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

class InsightDiscussionPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var model: InsightsViewModel
    private val route = AtomicReference<String>()
    private val fixture = DiscussionFixture()

    @Test fun cancelIsPrivateAndOnlyAnEditedConfirmedMessageIsSent() =
        withScreen(InsightDestination(id = "i1")) {
            openEditor()
            // Compose can capture dialog windows only on Android 9 and newer.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) screenshot("discussion")
            compose.onNodeWithText("Cancel").performClick()
            assertTrue(fixture.chats.isEmpty() && fixture.runs.isEmpty())
            openEditor()
            compose.onNode(hasSetTextAction()).performTextReplacement("Review this with me")
            compose.onNodeWithText("Use a regular chat", substring = true).performScrollTo().performClick()
            compose.onNodeWithText("Send in new chat").performClick()
            compose.waitUntil(10_000) { route.get() != null }
            assertEquals("chat/new-1?runId=run-1", route.get())
            val created = fixture.chats.single()
            assertTrue("\"assistantId\":null" in created && "\"fresh\":false" in created)
            assertTrue("dependency" !in created && "Review this" !in created)
            assertEquals(
                """{"conversationId":"new-1","content":[{"type":"text","text":"Review this with me"}]}""",
                fixture.runs.single(),
            )
        }

    @Test fun serverWithoutBudgetSkipsTheField() =
        withScreen(InsightDestination(settings = true)) {
            scroll("Allow investigations")
            compose.onNodeWithText("Daily model requests").assertDoesNotExist()
        }

    @Test fun budgetClampsValidatesAndSavesZero() {
        fixture.limit.set(50)
        withScreen(InsightDestination(settings = true)) {
            scroll("Save model limit")
            val field = compose.onNode(hasSetTextAction() and hasText("Daily model requests"))
            field.assertTextContains("12")
            screenshot("budget")
            field.performTextReplacement("13")
            compose.onNodeWithText("Save model limit").assertIsNotEnabled()
            field.performTextReplacement("0")
            compose.onNodeWithText("Save model limit").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.settings
                    ?.preferences
                    ?.dailyModelLimit == 0
            }
            assertEquals("""{"revision":0,"dailyModelLimit":0}""", fixture.saved.get())
        }
    }

    private fun openEditor() {
        compose.onNodeWithText("Discuss with GAIA").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction()).assertTextContains("\"The dependency cleared.\"", substring = true)
        compose.onNodeWithText("Send in new chat").assertIsNotEnabled()
    }

    private fun scroll(text: String) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performScrollTo()
    }

    private fun withScreen(
        destination: InsightDestination,
        test: () -> Unit,
    ) {
        MockWebServer().use { server ->
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            compose.setContent {
                GaiaTheme {
                    Surface(Modifier.fillMaxSize()) {
                        InsightsScreen(model, destination) { target, _ -> route.set(target) }
                    }
                }
            }
            compose.waitUntil(15_000) { model.state.value.settings != null && !model.state.value.busy }
            compose.waitForIdle()
            test()
        }
    }

    private fun screenshot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("gaiaInsightScreenshots") != "true") return
        compose.waitForIdle()
        val target = if (name == "discussion") compose.onNode(isDialog()) else compose.onRoot()
        File(compose.activity.cacheDir, "insights-$name.png").outputStream().use {
            assertTrue(target.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}

private class DiscussionFixture : Dispatcher() {
    private val data = InsightFixture()
    val limit = AtomicReference<Int>()
    val saved = AtomicReference<String>()
    val chats = CopyOnWriteArrayList<String>()
    val runs = CopyOnWriteArrayList<String>()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val body =
            when (request.path?.removePrefix("/api/v1/")) {
                "conversations" -> {
                    chats.add(request.body.readUtf8())
                    """{"id":"new-1","title":"Insight discussion","model":"test","fresh":false}"""
                }
                "runs" -> {
                    runs.add(request.body.readUtf8())
                    """{"conversationId":"new-1","runId":"run-1","status":"queued"}"""
                }
                "me/insights/status" -> extended(request, "modelRequestCeiling", 12)
                "me/insights/preferences" -> {
                    if (request.method == "PATCH") {
                        saved.set(request.body.clone().readUtf8())
                        limit.set(0)
                    }
                    extended(request, "dailyModelLimit", limit.get())
                }
                else -> return data.dispatch(request)
            }
        return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
    }

    private fun extended(
        request: RecordedRequest,
        key: String,
        value: Int?,
    ): String {
        val body = requireNotNull(data.dispatch(request).getBody()).readUtf8().trim()
        return if (limit.get() == null) body else body.dropLast(1) + ",\"$key\":$value}"
    }
}
