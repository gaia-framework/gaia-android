package com.gaiaframework.gaia.core.ui

import android.graphics.Bitmap
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.MessageWebSource
import com.gaiaframework.gaia.core.model.MessageWebSources
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.voice.LiveVoicePanel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.File

class MessageSourcesPresentationTest {
    @get:Rule(order = 0)
    val fontConfiguration =
        object : TestWatcher() {
            override fun starting(description: Description) {
                SourceSheetFixtureActivity.fixtureFontScale = if (description.methodName.startsWith("darkLargeText")) 2f else 1f
            }

            override fun finished(description: Description) {
                SourceSheetFixtureActivity.fixtureFontScale = 1f
            }
        }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<SourceSheetFixtureActivity>()

    private val discovered =
        MessageWebSource(
            "search",
            "search-tool",
            "https://example.com/search",
            "Discovered",
            "search_result",
            "2026-10-20T12:00:00Z",
            false,
        )
    private val opened =
        MessageWebSource(
            "opened",
            "open-tool",
            "https://example.com/opened",
            "<b>Opened 🌍 العربية</b>",
            "extracted_page",
            "2026-10-20T12:01:00Z",
            true,
        )
    private val sources = MessageWebSources(1, listOf(discovered, opened))

    @Test
    fun sourcesShortcutCountsUniquePagesAndHeaderCloseDismissesSheet() {
        compose.setContent {
            GaiaTheme(dynamicColor = false) {
                MessageSourcesMenu(MessageWebSources(1, listOf(opened, opened.copy(sourceRef = "duplicate")))) {}
            }
        }
        compose
            .onNodeWithText("Sources · 1")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        compose.onNodeWithContentDescription("More message actions").assertDoesNotExist()
        captureSources("shortcut")
        openSources()
        compose
            .onNodeWithContentDescription("Close sources")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.onNodeWithTag("web-sources-sheet").assertDoesNotExist()
        compose.onNodeWithText("Sources · 1").assertIsDisplayed().assertHasClickAction()
        openSources()
        compose.onNodeWithText("Opened", substring = false).assertIsDisplayed()
    }

    @Test
    fun citedFirstLiteralLabelsAndExactPublicNavigation() {
        val links = mutableListOf<String>()

        compose.setContent { GaiaTheme(darkTheme = false, dynamicColor = false) { MessageSourcesMenu(sources, links::add) } }
        openSources()

        compose.onNodeWithText("Opened", substring = false).assertIsDisplayed()
        compose.onNodeWithText("Search result").assertIsDisplayed()
        compose.onNodeWithText("Cited in answer").assertIsDisplayed()

        val first =
            compose
                .onNodeWithText(opened.title!!)
                .fetchSemanticsNode()
                .boundsInRoot.top
        val second =
            compose
                .onNodeWithText(discovered.title!!)
                .fetchSemanticsNode()
                .boundsInRoot.top

        assertTrue(first < second)
        captureSources("light")
        compose.onNodeWithText(opened.title!!).performClick()
        assertEquals(listOf(opened.url), links)
    }

    @Test
    fun darkLargeTextSheetRestoresAndUnsafeSourceIsOmitted() {
        val links = mutableListOf<String>()
        val unsafe = opened.copy(sourceRef = "unsafe", url = "javascript:alert(1)", title = "Unsafe")
        val restoration = StateRestorationTester(compose)

        restoration.setContent {
            GaiaTheme(darkTheme = true, dynamicColor = false) {
                MessageSourcesMenu(MessageWebSources(1, listOf(unsafe, discovered)), links::add)
            }
        }
        openSources()
        compose.onNodeWithText("Unsafe").assertDoesNotExist()
        compose.onNodeWithText("Discovered").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Unsafe").assertDoesNotExist()
        captureSources("dark-large")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Discovered"))
        compose.onNodeWithText("Discovered").assertIsDisplayed()
        assertTrue(links.isEmpty())
    }

    @Test
    fun searchAndOpenedPageShareOneDescriptiveCitedRow() {
        val links = mutableListOf<String>()
        val search = discovered.copy(url = "https://EXAMPLE.com:443/page#search", citedInAnswer = true)
        val placeholder = opened.copy(url = "https://example.com/page#opened", title = "example.com", citedInAnswer = false)
        val descriptive = placeholder.copy(sourceRef = "later", title = "Full opened headline")

        compose.setContent {
            GaiaTheme(dynamicColor = false) {
                MessageSourcesMenu(MessageWebSources(1, listOf(search, placeholder, descriptive)), links::add)
            }
        }
        openSources()
        compose.onNodeWithText("Full opened headline").assertIsDisplayed().performClick()
        compose.onNodeWithText("Discovered").assertDoesNotExist()
        compose.onNodeWithText("Search result").assertDoesNotExist()
        compose.onNodeWithText("Opened", substring = false).assertIsDisplayed()
        compose.onNodeWithText("Cited in answer").assertIsDisplayed()
        assertEquals(listOf("https://example.com/page#opened"), links)
    }

    @Test
    fun ordinaryAnswerDoesNotInventSources() {
        compose.setContent {
            GaiaTheme {
                Text("[Ordinary link](https://example.com/)")
                MessageSourcesMenu(null)
            }
        }
        compose.onNodeWithTag("web-sources-shortcut").assertDoesNotExist()
    }

    @Test
    fun groupedRowsKeepFullUrlAndRetrievalTimeInDetailsOnly() {
        val links = mutableListOf<String>()

        compose.setContent { GaiaTheme(darkTheme = false, dynamicColor = false) { MessageSourcesMenu(sources, links::add) } }
        openSources()

        compose.onNodeWithText("Cited in answer").assertIsDisplayed()
        compose.onNodeWithText("Other retrieved sources").assertIsDisplayed()
        compose.onNodeWithText(opened.url).assertDoesNotExist()
        compose.onNodeWithText("Retrieved", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Source details: ${opened.title}").performClick()

        compose.onNodeWithText(opened.url).assertIsDisplayed()
        compose.onNodeWithText("Retrieved ${opened.observedAt}").assertIsDisplayed()
        assertTrue(links.isEmpty())
        compose
            .onNodeWithText(opened.url)
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(listOf(opened.url), links)
        compose.onNodeWithText("Source details").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText(opened.url).assertDoesNotExist()
        compose.onNodeWithText(opened.title!!).performClick()
        assertEquals(listOf(opened.url, opened.url), links)
        assertEquals(listOf(discovered, opened), sources.entries)
    }

    @Test
    fun darkLargeTextTwentySourcesScrollToLastAndOpenDetails() {
        val many =
            (1..20).map { index ->
                discovered.copy(
                    sourceRef = "source-$index",
                    url = "https://example.com/page/$index",
                    title = "Source $index",
                    citedInAnswer = index == 1,
                )
            }

        compose.setContent {
            GaiaTheme(darkTheme = true, dynamicColor = false) { MessageSourcesMenu(MessageWebSources(1, many)) {} }
        }
        openSources()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Source 20"))
        compose.onNodeWithText("Source 20").assertIsDisplayed()
        captureSources("dark-large-twenty-compact")
        compose.onNodeWithContentDescription("Source details: Source 20").performClick()
        compose.onNodeWithText("https://example.com/page/20").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Source 20").assertIsDisplayed()
    }

    @Test
    fun endedVoiceTaskKeepsSourcesAvailableInNativeActivityDetails() {
        val task =
            RunRecovery(
                Run("run", "conversation", RunStatus.COMPLETED, "answer"),
                5,
                listOf(RunContent("text", text = "Saved result")),
                null,
                webSources = sources,
            )
        compose.setContent {
            GaiaTheme(dynamicColor = false) {
                LiveVoicePanel(VoiceSessionState(sessionId = "call"), VoiceReviewState(tasks = listOf(task)), {}, {})
            }
        }
        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithText("Saved result").assertIsDisplayed()
        openSources()
        compose.onNodeWithText("Search result").assertIsDisplayed()
        compose.onNodeWithText("Cited in answer").assertIsDisplayed()
    }

    private fun openSources() {
        compose.onNodeWithTag("web-sources-shortcut").performClick()
        compose.onNodeWithText("Sources").assertIsDisplayed()
    }

    private fun captureSources(name: String) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.waitForIdle(100, 3_000)
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val file = File(instrumentation.targetContext.cacheDir, "web-sources-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
