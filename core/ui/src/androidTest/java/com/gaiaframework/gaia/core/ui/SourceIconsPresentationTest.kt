package com.gaiaframework.gaia.core.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.MessageWebSource
import com.gaiaframework.gaia.core.model.MessageWebSources
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class SourceIconsPresentationTest {
    @get:Rule
    val compose = createAndroidComposeRule<SourceSheetFixtureActivity>()

    @Test
    fun twentySourcesUseLazyIconsAndGlobeFallbackInLightTokens() = verifySources(dark = false)

    @Test
    fun twentySourcesUseLazyIconsAndGlobeFallbackInDarkTokens() = verifySources(dark = true)

    @Test
    fun closingSheetCancelsPendingIconRequest() {
        val started = AtomicBoolean()
        val cancelled = AtomicBoolean()
        val release = CountDownLatch(1)
        val client =
            sourceIconHttpClient()
                .newBuilder()
                .eventListener(
                    object : EventListener() {
                        override fun canceled(call: Call) {
                            cancelled.set(true)
                        }
                    },
                ).addInterceptor {
                    started.set(true)
                    release.await(10, TimeUnit.SECONDS)
                    throw IOException("Cancelled fixture")
                }.build()
        val loader = sourceIconImageLoader(compose.activity, client)

        compose.setContent {
            GaiaTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalSourceIconImageLoader provides loader) {
                    MessageSourcesMenu(MessageWebSources(1, listOf(source(0))))
                }
            }
        }

        try {
            compose.onNodeWithTag("web-sources-shortcut").performClick()
            compose.waitUntil(3_000) { started.get() }
            compose.onAllNodesWithTag("source-icon-backplate", useUnmergedTree = true).assertCountEquals(0)

            Espresso.pressBack()
            compose.waitUntil(3_000) { cancelled.get() }
        } finally {
            release.countDown()
            loader.shutdown()
        }
    }

    private fun verifySources(dark: Boolean) {
        val requests = CopyOnWriteArrayList<okhttp3.Request>()
        val links = mutableListOf<String>()
        val bytes =
            ByteArrayOutputStream().use { output ->
                Bitmap
                    .createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                    .apply {
                        for (x in 2..3) for (y in 2..5) setPixel(x, y, android.graphics.Color.WHITE)
                        for (x in 4..5) for (y in 2..5) setPixel(x, y, android.graphics.Color.BLACK)
                    }.compress(Bitmap.CompressFormat.PNG, 100, output)
                output.toByteArray()
            }
        val client =
            sourceIconHttpClient()
                .newBuilder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    requests.add(request)

                    Response
                        .Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(if (request.url.encodedPath == "/failed.png") 404 else 200)
                        .message("Fixture")
                        .body(bytes.toResponseBody("image/png".toMediaType()))
                        .build()
                }.build()
        val loader = sourceIconImageLoader(compose.activity, client)
        val sources = MessageWebSources(1, (0 until 20).map(::source))

        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalSourceIconImageLoader provides loader) {
                    MessageSourcesMenu(sources, links::add)
                }
            }
        }

        try {
            compose.waitForIdle()
            assertTrue(requests.isEmpty())
            compose.onAllNodesWithTag("source-icon-globe", useUnmergedTree = true).assertCountEquals(0)
            compose.onAllNodesWithTag("source-icon-backplate", useUnmergedTree = true).assertCountEquals(0)

            compose.onNodeWithTag("web-sources-shortcut").performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("source-icon-image", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }

            // Finish Compose motion, then copy the node's rendered window pixels.
            // Whole-display screenshots can lag the window transition on API 26.
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(100, 3_000)

            compose.onNodeWithText("Source 0").assertIsDisplayed()
            assertTrue(requests.size < 20)
            assertFalse(requests.any { it.url.encodedPath == "/19.png" })
            assertTrue(requests.any { it.url.encodedPath == "/failed.png" })
            assertTrue(compose.onAllNodesWithTag("source-icon-globe", useUnmergedTree = true).fetchSemanticsNodes().size >= 2)
            val backplates = compose.onAllNodesWithTag("source-icon-backplate", useUnmergedTree = true)
            val loadedCount = compose.onAllNodesWithTag("source-icon-image", useUnmergedTree = true).fetchSemanticsNodes().size
            backplates.assertCountEquals(loadedCount)
            assertRenderedBackplate(dark)
            capture(if (dark) "dark" else "light")

            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Source 19"))
            compose.onNodeWithText("Source 19").assertIsDisplayed().performClick()
            assertEquals(listOf("https://example.com/page/19"), links)
            compose.waitUntil(10_000) { requests.any { it.url.encodedPath == "/19.png" } }

            requests.forEach {
                assertNull(it.header("Authorization"))
                assertNull(it.header("Cookie"))
                assertNull(it.header("Referer"))
            }
        } finally {
            loader.shutdown()
        }
    }

    private fun assertRenderedBackplate(dark: Boolean) {
        val plate = compose.onAllNodesWithTag("source-icon-backplate", useUnmergedTree = true).onFirst()
        val expected = Color(0xff767676).toArgb()

        if (Build.VERSION.SDK_INT >= 28) {
            val screenshot = plate.captureToImage().asAndroidBitmap()
            assertEquals(expected, screenshot.getPixel(screenshot.width / 2, screenshot.height / 8))
        } else {
            // Compose cannot PixelCopy dialog windows below API 28. Wait for the
            // system compositor to catch up, retaining the exact color assertion.
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            compose.waitUntil(5_000) {
                val bounds = plate.fetchSemanticsNode()
                val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                val x = (bounds.positionOnScreen.x + bounds.size.width / 2).roundToInt()
                val y = (bounds.positionOnScreen.y + bounds.size.height / 8).roundToInt()
                val output = File(instrumentation.targetContext.cacheDir, "web-source-icons-api26-$dark.png")
                output.outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
                screenshot.getPixel(x, y) == expected
            }
        }
    }

    private fun capture(theme: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val image = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val output = File(instrumentation.targetContext.cacheDir, "web-source-icons-$theme.png")

        output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun source(index: Int): MessageWebSource =
        MessageWebSource(
            "source-$index",
            "tool-$index",
            "https://example.com/page/$index",
            "Source $index",
            if (index == 0) "extracted_page" else "search_result",
            "2026-10-26T12:00:00Z",
            index == 0,
            faviconUrl =
                when (index) {
                    1 -> "https://icons.example.com/failed.png"
                    2 -> null
                    3 -> "https://localhost/private.png"
                    else -> "https://icons.example.com/$index.png?v=3"
                },
        )
}
