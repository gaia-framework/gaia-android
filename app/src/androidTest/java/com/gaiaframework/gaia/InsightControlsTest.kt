package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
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
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

class InsightControlsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var model: InsightsViewModel
    private val fixture = ControlFixture()

    @Test fun previewHidesInboxAndFocusCanBeClearedIndependently() =
        screen {
            click("Preview only")
            ready { it.settings?.previewOnly == true }
            compose.onNodeWithContentDescription("Back to insights").performClick()
            ready { !it.settingsOpen }
            compose.onNodeWithText("Review the Android release").assertDoesNotExist()
            compose.onNodeWithText("Preview only is on", substring = true).assertExists()
            compose.onNodeWithContentDescription("Insight settings").performClick()
            ready { it.settingsOpen && it.settings?.sources?.isNotEmpty() == true }
            click("Preview only")
            ready { it.settings?.previewOnly == false }
            click("Delivery")
            click("Wait until I’m available")
            ready { it.settings?.preferences?.respectAvailability == true }
            click("4 hours")
            ready { it.settings?.preferences?.focusUntil != null }
            val until =
                Instant.parse(
                    model.state.value.settings
                        ?.preferences
                        ?.focusUntil,
                )
            assertTrue(until.epochSecond - Instant.now().epochSecond in 14340L..14401L)
            scroll("End focus")
            screenshot("focus")
            click("End focus")
            ready { it.settings?.preferences?.focusUntil == null }
            assertEquals("""{"revision":0,"focusUntil":null}""", fixture.changes.last())
            assertEquals(
                true,
                model.state.value.settings
                    ?.preferences
                    ?.respectAvailability,
            )
        }

    @Test fun identityRequiresExplicitSourceAndLearningPermission() =
        screen {
            click("Topics")
            scroll("Reflect on feedback")
            compose.onNodeWithText("Reflect on feedback").assertIsNotEnabled()
            click("Adapt to my feedback")
            ready { it.settings?.preferences?.personalize == true }
            compose.onNodeWithText("Reflect on feedback").assertIsNotEnabled()
            click("Sources")
            click("Identity access")
            ready {
                "identity" in
                    it.settings
                        ?.preferences
                        ?.sources
                        .orEmpty()
            }
            click("Topics")
            click("Reflect on feedback")
            ready { it.settings?.preferences?.reflectOnFeedback == true }
            compose.onNodeWithText("Reflect on feedback").assertIsOn()
            assertEquals("""{"revision":0,"reflectOnFeedback":true}""", fixture.changes.last())
        }

    @Test fun choosesDeadlineOffsetAndWaitsForConfirmation() =
        screen(InsightDestination(id = "i1")) {
            click("Choose reminder time")
            compose.onNodeWithText("15 minutes before").performScrollTo().performClick()
            screenshot("times", dialog = true)
            compose.onNodeWithText("Preview reminder").performClick()
            ready { it.preview != null }
            assertEquals("before_15m", fixture.preview!!.getString("reminderTiming"))
            assertTrue(!fixture.preview!!.has("remindAt"))
            compose.onNodeWithText("Confirming starts a new chat", substring = true).assertExists()
            compose.onNodeWithText("Cancel").performClick()
            ready { it.preview == null }
            assertTrue(!fixture.base.executed.get())
        }

    @Test fun withoutDeadlineCustomSendsOnlyTheChosenInstant() {
        fixture.hasDeadline = false
        screen(InsightDestination(id = "i1")) {
            click("Choose reminder time")
            compose.onNodeWithText("At the deadline").assertDoesNotExist()
            compose.onNodeWithText("Custom date and time").performScrollTo().performClick()
            compose.onNodeWithText("Choose date").performScrollTo().assertIsEnabled()
            compose.onNodeWithText("Preview reminder").performClick()
            ready { it.preview != null }
            val body = requireNotNull(fixture.preview)
            assertEquals("custom", body.getString("reminderTiming"))
            assertTrue(Instant.parse(body.getString("remindAt")).isAfter(Instant.now()))
            assertTrue(!fixture.base.executed.get())
        }
    }

    @Test fun legacyServersKeepOneStepPreview() {
        fixture.legacy = true
        screen(InsightDestination(id = "i1")) {
            click("Preview reminder")
            ready { it.preview != null }
            assertEquals(2, fixture.preview!!.length())
            assertTrue(!fixture.base.executed.get())
        }
    }

    private fun click(text: String) {
        scroll(text)
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    private fun scroll(text: String) {
        val lists = compose.onAllNodes(hasScrollAction())
        val target = if (model.state.value.settingsOpen) lists.onFirst() else lists.onLast()
        target.performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performScrollTo()
    }

    private fun screen(
        destination: InsightDestination = InsightDestination(settings = true),
        test: () -> Unit,
    ) {
        MockWebServer().use { server ->
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            compose.setContent {
                GaiaTheme {
                    Surface(Modifier.fillMaxSize()) {
                        InsightsScreen(model, destination) { _, _ -> error("Unexpected navigation") }
                    }
                }
            }
            ready { it.settings != null }
            test()
        }
    }

    private fun ready(check: (InsightsUiState) -> Boolean) {
        compose.waitUntil(15_000) { model.state.value.let { !it.busy && check(it) } }
        compose.waitForIdle()
    }

    private fun screenshot(
        name: String,
        dialog: Boolean = false,
    ) {
        if (InstrumentationRegistry.getArguments().getString("gaiaInsightScreenshots") != "true") return
        if (dialog && android.os.Build.VERSION.SDK_INT < 28) return
        compose.waitForIdle()
        val target = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
        File(compose.activity.cacheDir, "insights-$name.png").outputStream().use {
            assertTrue(target.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}

private class ControlFixture : Dispatcher() {
    val base = InsightFixture()
    val changes = CopyOnWriteArrayList<String>()
    private val choices = JSONObject("""{"shadow":false,"focusUntil":null,"reflectOnFeedback":false,"respectAvailability":false}""")

    @Volatile var hasDeadline = true

    @Volatile var legacy = false

    @Volatile var preview: JSONObject? = null

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path?.removePrefix("/api/v1/me/insights/")
        if (path == "i1/actions/preview") preview = JSONObject(request.body.clone().readUtf8())
        if (request.method == "PATCH") {
            val body = request.body.clone().readUtf8()
            changes.add(body)
            val patch = JSONObject(body)
            patch.keys().forEach { choices.put(it, patch.get(it)) }
        }
        val result = base.dispatch(request)
        if (path !in setOf("status", "preferences", "i1", "sources")) return result
        val json = JSONObject(requireNotNull(result.getBody()).readUtf8())
        when (path) {
            "status" ->
                if (!legacy) {
                    json
                        .put("shadow", choices.getBoolean("shadow"))
                        .put("serverShadow", false)
                        .put("timedReminders", true)
                        .put("notificationCeiling", 4)
                        .put("serverTime", Instant.now().toString())
                }
            "preferences" -> if (!legacy) choices.keys().forEach { json.put(it, choices.get(it)) }
            "sources" ->
                json.getJSONArray("sources").put(
                    JSONObject("""{"id":"identity","kind":"identity","label":"Identity access","description":"Review feedback."}"""),
                )
            "i1" -> {
                json.put("actions", JSONArray("""["create_reminder"]"""))
                if (hasDeadline) json.put("confirmedDueAt", Instant.now().plusSeconds(86000).toString())
            }
        }
        return MockResponse().setHeader("Content-Type", "application/json").setBody(json.toString())
    }
}
