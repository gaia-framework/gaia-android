package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.feature.insights.InsightDestination
import com.gaiaframework.gaia.feature.insights.InsightsScreen
import com.gaiaframework.gaia.feature.insights.InsightsUiState
import com.gaiaframework.gaia.feature.insights.InsightsViewModel
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

class InsightVisitPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var model: InsightsViewModel
    private val fixture = VisitFixture()

    @Test fun locatesDeliveryScheduleAndScopeWithoutChangingAccess() =
        withScreen {
            compose.onNodeWithText("Private inbox").assertExists()
            compose.onNodeWithText("Inbox only · Alerts are off").assertExists()
            compose.onNodeWithText("Controls").performClick()
            ready { it.settingsOpen }
            compose.onNodeWithText("Preview only").assertDoesNotExist()
            screenshot("settings")
            jump("Delivery")
            compose.onNodeWithText("Wait until I’m available").assertDoesNotExist()
            compose.onNodeWithText("notification bell", substring = true).assertExists()
            screenshot("delivery")
            jump("Sources")
            compose.onNodeWithText("Project · Android release").assertExists()
            compose.onNodeWithText("Ask about missing dates").assertDoesNotExist()
            screenshot("sources")
            jump("Schedule")
            compose.onNodeWithText("Quiet hours and briefing").assertExists()
            screenshot("schedule")
            assertFalse(fixture.mutated.get())
        }

    @Test fun revokesExistingPermissionWhenTheServerDisablesInsights() {
        fixture.data.available.set(false)
        fixture.data.voice.set(true)
        withScreen {
            compose.onNodeWithText("Controls").performClick()
            ready { it.settingsOpen }
            jump("Delivery")
            compose.onNodeWithText("In-app alerts").assertIsNotEnabled()
            compose
                .onNodeWithText("Voice offers")
                .assertIsEnabled()
                .performScrollTo()
                .performClick()
            ready { it.settings?.preferences?.voice == false }
            compose.onNodeWithText("Voice offers").assertIsNotEnabled()
            jump("Sources")
            compose.onNodeWithText("Saved memory").assertIsEnabled()
            compose.onNodeWithText("Project · Android release").assertIsNotEnabled()
        }
    }

    @Test fun unavailableWorkerDoesNotPromiseAnEmptyInboxIsUpToDate() {
        fixture.data.running.set(false)
        fixture.data.snoozed.set(true)
        withScreen {
            compose.onNodeWithText("Background checks are unavailable.", substring = true).assertExists()
            compose.onNodeWithText("No active insights", substring = true).assertDoesNotExist()
        }
    }

    private fun jump(text: String) {
        scroll(text)
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    @Test fun reviewLeavesTheInboxUntouched() =
        withScreen {
            screenshot("inbox")
            compose.onNodeWithText("Since my last visit").performClick()
            ready { it.updates != null }
            compose.onNodeWithText("Urgent · 1").assertExists()
            screenshot("updates")
            compose
                .onAllNodes(hasText("Review evidence"))
                .onFirst()
                .performScrollTo()
                .performClick()
            ready { it.detail != null }
            compose.onNodeWithText("Evidence").assertExists()
            screenshot("evidence")
            compose.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText("Revision 3 · Evidence updated"))
            compose.onNodeWithContentDescription("Back to insights").performClick()
            ready { it.detail == null }
            scroll("For review · 1")
            scroll("Suggestions · 1")
            assertFalse(fixture.reviewed.get())
            scroll("Mark updates reviewed")
            compose.onNodeWithText("Mark updates reviewed").performClick()
            ready { it.updates?.items?.isEmpty() == true }
            assertTrue(fixture.reviewed.get())
            compose.onNodeWithText("You’re caught up.").assertExists()
            compose.onNodeWithContentDescription("Back to insights").performClick()
            ready { it.items.size == 1 }
            assertFalse(fixture.mutated.get())
        }

    @Test fun comparesSettingsWithoutSendingOrSaving() =
        withScreen {
            compose.onNodeWithText("Why was GAIA quiet?").performClick()
            ready { it.report != null }
            compose.onNodeWithText("In-app alerts").performScrollTo().performClick()
            compose.onNodeWithText("Preview changes").performScrollTo().performClick()
            ready { it.report?.preview != null }
            compose.onNodeWithText("No insights could interrupt you now.").assertExists()
            compose.onNodeWithText("1 insight could interrupt you now.").assertExists()
            compose.onNodeWithText("0").assertDoesNotExist()
            assertFalse(fixture.mutated.get())
            screenshot("quiet")
            compose.onNodeWithText("In-app alerts").performScrollTo().performClick()
            compose.onNodeWithText("1 insight could interrupt you now.").assertDoesNotExist()
        }

    @Test fun quietIsAvailableWhilePaused() {
        fixture.data.paused.set(true)
        withScreen {
            compose.onNodeWithText("Since my last visit").assertDoesNotExist()
            screenshot("paused")
            compose.onNodeWithText("Why was GAIA quiet?").performClick()
            ready { it.report != null }
            compose.onNodeWithText("Checks are paused.").assertExists()
            assertFalse(fixture.mutated.get())
        }
    }

    private fun withScreen(test: () -> Unit) {
        MockWebServer().use { server ->
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            compose.setContent {
                GaiaTheme {
                    Surface(Modifier.fillMaxSize()) {
                        InsightsScreen(model, InsightDestination()) { _, _ -> }
                    }
                }
            }
            ready { it.settings != null }
            test()
        }
    }

    private fun ready(matches: (InsightsUiState) -> Boolean) {
        compose.waitUntil(15_000) { !model.state.value.busy && matches(model.state.value) }
        compose.waitForIdle()
    }

    private fun scroll(text: String) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performScrollTo()
    }

    private fun screenshot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("gaiaInsightScreenshots") != "true") return
        compose.waitForIdle()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(compose.activity.cacheDir, "insights-$name.png").outputStream().use {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}

private class VisitFixture : Dispatcher() {
    val data = InsightFixture(reviews = true)
    val reviewed = AtomicBoolean()
    val mutated = AtomicBoolean()
    private val now = "2026-12-12T09:00:00Z"
    private val urgent = data.insight.replace("\"urgent\":false", "\"urgent\":true").replace("\"read\":true", "\"read\":false")

    override fun dispatch(request: RecordedRequest): MockResponse {
        val body =
            when (request.path?.removePrefix("/api/v1/me/insights")) {
                "/catch-up" -> updates()
                "/catch-up/acknowledge" -> {
                    reviewed.set(request.body.readUtf8() == """{"checkpoint":"batch"}""")
                    """{"reviewed":3}"""
                }
                "/quiet" -> report(request.body.readUtf8())
                "/i1" -> urgent.dropLast(1) + ""","revisions":[{"revision":3,"at":"$now","reason":"evidence_updated"}]}"""
                else -> {
                    if (request.method != "GET") mutated.set(true)
                    return data.dispatch(request)
                }
            }
        return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
    }

    private fun updates(): String {
        val review = data.insight.replace("i1", "i2").replace("Review the Android release", "Schedule the design review")
        val suggestion =
            data.insight
                .replace("i1", "i3")
                .replace("verified\"", "suggestion\"")
                .replace("Review the Android release", "Consider sharing release notes")
        val rows = if (reviewed.get()) "" else "$urgent,$review,$suggestion"
        return """{"items":[$rows],"asOf":"$now","checkpoint":"batch","remaining":0}"""
    }

    private fun report(body: String): String {
        val proposed = if ("\"toast\":true" in body) """{"eligible":1,"reasons":[]}""" else "null"
        val reason = if (data.paused.get()) "Checks are paused." else "All interruption channels are off."
        return """
            {"asOf":"$now","eligible":0,"reasons":[{"code":"global","label":"$reason","count":0},
            {"code":"suggestion","label":"Suggestions stay in your inbox.","count":2}],"preview":$proposed}
        """
    }
}
