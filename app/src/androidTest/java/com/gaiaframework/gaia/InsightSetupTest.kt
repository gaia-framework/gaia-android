package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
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

class InsightSetupTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val fixture = SetupFixture()
    private lateinit var model: InsightsViewModel

    @Test fun firstVisitNeverGrantsAdditionalPermissions() = setup(false, 1f, "light")

    @Test fun largeTextSetupKeepsEveryChoiceReachable() = setup(true, 1.6f, "large-dark")

    private fun setup(
        dark: Boolean,
        scale: Float,
        theme: String,
    ) {
        MockWebServer().use { server ->
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            compose.setContent {
                GaiaTheme(darkTheme = dark, dynamicColor = false) {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                        Surface(Modifier.fillMaxSize()) {
                            InsightsScreen(model, InsightDestination()) { _, _ -> error("Unexpected navigation") }
                        }
                    }
                }
            }
            ready(0)
            capture("welcome-$theme")
            click("Set up Insights")
            ready(0)
            capture("start-$theme")
            assertTrue(fixture.patches.isEmpty())
            click("Enable insights")
            ready(1)
            capture("next-$theme")
            click("Choose sources")
            compose.onNodeWithText("Sources and access").assertIsDisplayed()
            capture("sources-$theme")
            filterSources(theme)
            click("Saved memory")
            ready(2)
            click("Continue to topics")
            compose.onNodeWithText("How often should GAIA speak up?").assertIsDisplayed()
            click("Commitments")
            ready(3)
            click("Permissions")
            capture("permissions-$theme")
            assertEquals(listOf("enabled", "sources", "categories"), fixture.patches.map { it.single() })
            val prefs = requireNotNull(model.state.value.settings).preferences
            assertEquals(listOf("memory"), prefs.sources)
            assertEquals(listOf("commitment"), prefs.categories)
            assertTrue(!prefs.model && !prefs.toast && !prefs.push && !prefs.voice)
        }
    }

    private fun filterSources(theme: String) {
        val search = compose.onNodeWithText("Find a source")
        search.performScrollTo().performTextReplacement("Unknown source")
        compose.onNodeWithText("No matching sources.").assertExists()
        compose.onNodeWithContentDescription("Clear search").performClick()
        search.performTextReplacement("MEMORY")
        compose.onNodeWithText("1 shown · 0 allowed in total").assertExists()
        capture("filtered-$theme")
        assertEquals(listOf(setOf("enabled")), fixture.patches)
    }

    private fun ready(revision: Long) {
        compose.waitUntil(15_000) {
            val state = model.state.value
            !state.busy && state.settings?.preferences?.revision == revision
        }
        compose.waitForIdle()
    }

    private fun click(text: String) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("gaiaInsightScreenshots") != "true") return
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        File(compose.activity.cacheDir, "setup-$name.png").outputStream().use {
            assertTrue(
                compose
                    .onRoot()
                    .captureToImage()
                    .asAndroidBitmap()
                    .compress(Bitmap.CompressFormat.PNG, 100, it),
            )
        }
    }
}

private class SetupFixture : Dispatcher() {
    private val base = InsightFixture(reviews = true)
    val patches = CopyOnWriteArrayList<Set<String>>()
    private val choices =
        JSONObject()
            .put("enabled", false)
            .put("investigate", false)
            .put("sources", JSONArray())
            .put("categories", JSONArray())

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path?.removePrefix("/api/v1/me/insights")
        if (path == "/sources") {
            val sources = JSONArray()
            sources.put(JSONObject("""{"id":"memory","kind":"memory","label":"Saved memory","description":"Review commitments."}"""))
            repeat(6) { index ->
                val project = """{"id":"project:p$index","kind":"project","label":"Project $index","description":"Check deadlines."}"""
                sources.put(JSONObject(project))
            }
            return json(JSONObject().put("sources", sources))
        }
        if (path == "") return json(JSONObject().put("items", JSONArray()))
        if (path != "/preferences") return base.dispatch(request)
        if (request.method == "PATCH") {
            val patch = JSONObject(request.body.clone().readUtf8())
            if (patch.getInt("revision") != patches.size) return MockResponse().setResponseCode(409)
            patches.add(patch.keys().asSequence().toSet() - "revision")
            patch.keys().forEach { choices.put(it, patch.get(it)) }
        }
        val prefs = JSONObject(requireNotNull(base.dispatch(request).getBody()).readUtf8())
        choices.keys().forEach { prefs.put(it, choices.get(it)) }
        return json(prefs.put("revision", patches.size))
    }

    private fun json(value: JSONObject) = MockResponse().setHeader("Content-Type", "application/json").setBody(value.toString())
}
