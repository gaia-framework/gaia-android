package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.feature.insights.InsightDestination
import com.gaiaframework.gaia.feature.insights.InsightsScreen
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
import java.util.concurrent.CopyOnWriteArrayList

private const val DATE_LABEL = "Ask about missing dates"

class InsightDateQuestionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var model: InsightsViewModel
    private val fixture = DateFixture()

    @Test fun asksInContextOnlyWithPermissionAndWithoutChangingAlertSettings() {
        fixture.learned = false
        withSources {
            val toggle = compose.onNodeWithText(DATE_LABEL)
            toggle.assertIsOff().assertIsNotEnabled()
            compose.onNodeWithText("Allow learned memory here", substring = true).assertExists()
            compose.onNodeWithText("Learned memory").performScrollTo().performClick()
            ready { "learned" in it.sources }
            toggle.assertIsEnabled().performScrollTo().performClick()
            ready { it.clarifyDates == true }
            toggle.assertIsOn()
            assertEquals("""{"revision":0,"clarifyDates":true}""", fixture.changes.last())
            compose.onNodeWithText("same chat or call", substring = true).assertExists()
            compose.onNodeWithText("Fresh chats and calls are excluded", substring = true).assertExists()
            screenshot()
            compose.onNodeWithText("Learned memory").performScrollTo().performClick()
            ready { it.clarifyDates == false && "learned" !in it.sources }
            toggle.assertIsOff().assertIsNotEnabled()
            assertEquals("""{"revision":0,"sources":["memory"]}""", fixture.changes.last())
        }
    }

    @Test fun missingCommitmentsKeepsQuestionsOff() {
        fixture.commitments = false
        withSources {
            compose.onNodeWithText(DATE_LABEL).assertIsNotEnabled()
            compose.onNodeWithText("Turn on Commitments in Topics", substring = true).assertExists()
            assertTrue(fixture.changes.isEmpty())
        }
    }

    @Test fun pausedServerAllowsTurningOffQuestions() {
        fixture.selected = true
        fixture.base.available.set(false)
        withSources {
            compose
                .onNodeWithText(DATE_LABEL)
                .assertIsOn()
                .assertIsEnabled()
                .performScrollTo()
                .performClick()
            ready { it.clarifyDates == false }
            compose.onNodeWithText(DATE_LABEL).assertIsNotEnabled()
            assertEquals("""{"revision":0,"clarifyDates":false}""", fixture.changes.single())
        }
    }

    private fun withSources(test: () -> Unit) {
        MockWebServer().use { server ->
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            compose.setContent {
                GaiaTheme {
                    Surface(Modifier.fillMaxSize()) {
                        InsightsScreen(model, InsightDestination(settings = true)) { _, _ -> error("Unexpected navigation") }
                    }
                }
            }
            ready { true }
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Sources"))
            compose.onNodeWithText("Sources").performScrollTo().performClick()
            compose.waitForIdle()
            test()
        }
    }

    private fun ready(check: (InsightPreferences) -> Boolean) {
        compose.waitUntil(15_000) {
            val state = model.state.value
            !state.busy && state.settings?.preferences?.let(check) == true
        }
        compose.waitForIdle()
    }

    private fun screenshot() {
        if (InstrumentationRegistry.getArguments().getString("gaiaInsightScreenshots") != "true") return
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(compose.activity.cacheDir, "insights-dates.png").outputStream().use {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}

private class DateFixture : Dispatcher() {
    val base = InsightFixture()
    val changes = CopyOnWriteArrayList<String>()

    @Volatile var selected = false

    @Volatile var commitments = true

    @Volatile var learned = true

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path?.removePrefix("/api/v1/me/insights/")
        if (path != "preferences" && path != "sources") return base.dispatch(request)
        if (request.method == "PATCH") {
            val body = request.body.clone().readUtf8()
            changes.add(body)
            val patch = JSONObject(body)
            if (patch.has("sources")) learned = "learned" in patch.getJSONArray("sources").toString()
            selected = patch.optBoolean("clarifyDates", selected) && learned && commitments
        }
        val response = JSONObject(requireNotNull(base.dispatch(request).getBody()).readUtf8())
        if (path == "sources") {
            response.getJSONArray("sources").put(
                JSONObject("""{"id":"learned","kind":"memory","label":"Learned memory","description":"Use eligible commitments."}"""),
            )
        } else {
            response.put("clarifyDates", selected)
            if (learned) response.getJSONArray("sources").put("learned")
            if (!commitments) response.put("categories", JSONArray())
        }
        return MockResponse().setHeader("Content-Type", "application/json").setBody(response.toString())
    }
}
