package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.chat.MessagePage
import com.gaiaframework.gaia.core.domain.chat.PageRequest
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.SourcePreview
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.ui.ConversationSources
import com.gaiaframework.gaia.core.ui.SourcePreviewSheet
import com.gaiaframework.gaia.feature.chats.ChatsAction
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationListPane
import com.gaiaframework.gaia.feature.chats.ConversationTimeline
import com.gaiaframework.gaia.feature.chats.TranscriptDirection
import com.gaiaframework.gaia.feature.chats.TranscriptWindow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ConversationContinuityPresentationTest {
    @get:Rule val compose = createComposeRule()
    private val chat =
        ConversationSummary(
            "release",
            "Framework release",
            "GAIA",
            null,
            null,
            true,
            100000,
            99999,
            null,
            null,
            pinRevision = 2,
            pinnedAt = "2026-12-21T12:00:00Z",
            fresh = false,
            messagePagingSupported = true,
        )
    private val source = ConversationSource("android", "m50000", "Android release", "2026-12-21T15:00:00Z")

    @Test fun pinnedSectionAndMenuSurviveRestoration() {
        val restore = StateRestorationTester(compose)
        val recent = chat.copy(id = "notes", title = "Research notes", hasUnread = false, pinnedAt = null, fresh = true)
        val second = chat.copy(id = "android", title = source.title, hasUnread = false, pinnedAt = "2026-12-20T12:00:00Z")
        val actions = mutableListOf<ChatsAction>()
        restore.setContent {
            GaiaTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ConversationListPane(ChatsUiState(conversations = listOf(recent, second, chat), isLoading = false), actions::add)
                }
            }
        }
        compose.onNodeWithText("Pinned").assertIsDisplayed()
        compose.onNodeWithText(chat.title).assertIsDisplayed()
        compose.onNodeWithText(recent.title).assertIsDisplayed()
        capture("pinned")
        compose.onNodeWithText("Pinned").performClick()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(chat.title).assertDoesNotExist()
        compose.onNodeWithText("Pinned").performClick()
        compose.onAllNodesWithContentDescription("Conversation options")[0].performClick()
        compose.onNodeWithText("Unpin chat").assertIsDisplayed()
        capture("unpin")
        compose.onNodeWithText("Unpin chat").performClick()
        compose.runOnIdle { assertEquals(ChatsAction.Pin(chat.id, 2, false), actions.single()) }
    }

    @Test fun duplicateTitlesCanBeSelectedByNumberAcrossSections() {
        val pinned = chat.copy(id = "b")
        val recent = chat.copy(id = "a", pinnedAt = null)
        val actions = mutableListOf<ChatsAction>()
        compose.setContent {
            GaiaTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ConversationListPane(ChatsUiState(conversations = listOf(pinned, recent), isLoading = false), actions::add)
                }
            }
        }
        compose.onNodeWithText("Framework release (2)").assertIsDisplayed()
        compose.onNodeWithText("Framework release (1)").assertIsDisplayed()
        capture("duplicate-titles")
        compose.onNodeWithText("Search conversations").performTextReplacement("release (1)")
        closeSoftKeyboard()
        compose.onNodeWithText("Framework release (2)").assertDoesNotExist()
        compose.onNodeWithText("Framework release (1)").performClick()
        compose.runOnIdle { assertEquals(ChatsAction.SelectConversation("a"), actions.single()) }
    }

    @Test fun collapsedPinsRemainSearchableAndAccessibleFromLongPress() {
        val older = chat.copy(title = "Android release", projectId = "project", lastActivityAt = "2026-12-21T12:30:00Z")
        val recent = chat.copy(id = "fresh", title = "Release notes", pinnedAt = null, fresh = true)
        val actions = mutableListOf<ChatsAction>()
        var state by mutableStateOf(ChatsUiState(conversations = listOf(recent, older), isLoading = false))
        compose.setContent {
            GaiaTheme(darkTheme = true) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.25f)) {
                    Surface(Modifier.fillMaxSize().safeDrawingPadding()) { ConversationListPane(state, actions::add) }
                }
            }
        }
        compose.onNodeWithText("Pinned").performClick()
        compose.onNodeWithText(older.title).assertDoesNotExist()
        compose.onNodeWithText("Search conversations").performTextReplacement("release")
        closeSoftKeyboard()
        compose.onAllNodesWithText(older.title).assertCountEquals(1)
        compose.onNodeWithText("Project", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Fresh", substring = true).assertIsDisplayed()
        capture("search-dark")
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText(older.title).assertDoesNotExist()
        compose.onNodeWithText(recent.title).performTouchInput { longClick() }
        compose.onNodeWithText("Pin chat").performClick()
        compose.runOnIdle {
            assertEquals(ChatsAction.Pin(recent.id, 2, true), actions.single())
            state = state.copy(pinning = setOf(recent.id))
        }
        compose.onNodeWithText("Saving pin…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Conversation options").performClick()
        compose.onNodeWithText("Pin chat").assertIsNotEnabled()
    }

    @Test fun confirmedPinExpandsItsGroupAndUnpinReturnsToRecent() {
        val target = chat.copy(id = "project", title = "Android packaging", pinnedAt = null, projectId = "android")
        var rows by mutableStateOf(listOf(target, chat))
        compose.setContent {
            GaiaTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ConversationListPane(ChatsUiState(conversations = rows, isLoading = false)) { action ->
                        if (action is ChatsAction.Pin) {
                            rows =
                                rows.map { row ->
                                    if (row.id == action.id) {
                                        val pin = "2026-12-22T11:00:00Z".takeIf { action.pinned }
                                        row.copy(pinnedAt = pin, pinRevision = action.revision + 1)
                                    } else {
                                        row
                                    }
                                }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Pinned").performClick()
        compose.onNodeWithText(target.title).performTouchInput { longClick() }
        compose.onNodeWithText("Pin chat").performClick()
        compose.onNodeWithText(chat.title).assertIsDisplayed()
        compose.onAllNodesWithText(target.title).assertCountEquals(1)
        compose.onNodeWithText("Recent").assertDoesNotExist()
        compose.onNodeWithText(target.title).performTouchInput { longClick() }
        compose.onNodeWithText("Unpin chat").performClick()
        compose.onNodeWithText("Recent").assertIsDisplayed()
        compose.onAllNodesWithText(target.title).assertCountEquals(1)
        capture("returned-dark")
    }

    @Test fun sharedServerReleaseChats() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("continuitySharedBridge")
        assumeTrue("Only the selected shared fixture", bridge != null)
        val expected = checkNotNull(args.getString("pinnedRelease")).toBooleanStrict()
        val chats =
            runBlocking {
                val connection = NativeAcceptanceConnection.create(checkNotNull(bridge))
                try {
                    NetworkConversationRepository(
                        connection.retrofit.create(GaiaApi::class.java),
                        connection.retrofit.create(AssistantApi::class.java),
                    ).conversations()
                } finally {
                    connection.close()
                }
            }
        val title = args.getString("sharedTitle") ?: "Release"
        val release = chats.filter { it.title == title }
        val ordinaryId = args.getString("androidId")
        if (ordinaryId == null) {
            assertEquals(2, release.size)
        } else {
            val otherId = checkNotNull(args.getString("shortId"))
            val ordinary = release.filter { it.projectId == null && it.assistantId == null && it.fresh != true }
            assertEquals(setOf(ordinaryId, otherId), ordinary.map { it.id }.toSet())
            assertEquals(expected, ordinary.single { it.id == otherId }.pinnedAt != null)
            assertEquals(release.size, release.distinctBy { it.id }.size)
        }
        assertEquals(if (expected) 1 else 0, release.count { it.pinnedAt != null })
        compose.setContent {
            GaiaTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ConversationListPane(ChatsUiState(conversations = chats, isLoading = false)) {}
                }
            }
        }
        compose.onNodeWithText("Search conversations").performTextReplacement(title.lowercase())
        closeSoftKeyboard()
        compose.onAllNodesWithText("$title (", substring = true).assertCountEquals(release.size)
        if (expected) compose.onNodeWithText("Pinned").assertIsDisplayed() else compose.onNodeWithText("Pinned").assertDoesNotExist()
        capture(if (expected) "shared-pins" else "shared-unpinned")
    }

    @Test fun showSharedHistory() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("historyBridge")
        assumeTrue("Requires a disposable history fixture", bridge != null)
        val anchor = checkNotNull(args.getString("midpointId"))
        val id = checkNotNull(args.getString("androidId"))
        runBlocking {
            val connection = NativeAcceptanceConnection.create(checkNotNull(bridge))
            try {
                val repository =
                    NetworkConversationRepository(
                        connection.retrofit.create(GaiaApi::class.java),
                        connection.retrofit.create(AssistantApi::class.java),
                    )
                val summary = repository.conversation(id)
                check(summary.id == id && summary.messagePagingSupported == true && summary.fresh != true)
                val current = repository.page(id, PageRequest())
                check(current.messages.size == 50 && current.atLatest && current.latest == 50000L)
                val earlier = repository.page(id, PageRequest(around = anchor))
                check(earlier.messages.single { it.id == anchor }.sequence == 25000L)
                showDecision(summary, current, earlier, anchor)
            } finally {
                connection.close()
            }
        }
    }

    private fun showDecision(
        summary: ConversationSummary,
        current: MessagePage,
        earlier: MessagePage,
        anchor: String,
    ) {
        var state by mutableStateOf(
            ChatsUiState(
                conversations = listOf(summary),
                selectedConversationId = summary.id,
                showConversationList = false,
                isLoading = false,
                messages = earlier.messages,
                window = TranscriptWindow(listOf(earlier)),
                sourceMessageId = anchor,
                fresh = false,
            ),
        )
        compose.setContent {
            GaiaTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ConversationTimeline(state, 0, {}, { action ->
                        if (action == ChatsAction.Page(TranscriptDirection.Latest)) {
                            state =
                                state.copy(
                                    messages = current.messages,
                                    sourceMessageId = null,
                                    window = TranscriptWindow(listOf(current), latestRequest = 1),
                                )
                        }
                    })
                }
            }
        }
        compose.onNodeWithText("Cited source message").assertIsDisplayed()
        capture("launch-anchor")
        compose.onNodeWithText("Jump to latest", substring = true).performClick()
        compose.onNodeWithText("installer passed", substring = true).assertIsDisplayed()
        capture("launch-final")
    }

    @Test fun pageAroundEarlierMessageAndReturnToLatest() {
        val earlier = (49975..50024).map { message(it, "Android test note $it") }
        val page = MessagePage(earlier, "before", "after", 99999, false)
        val original =
            ChatsUiState(
                conversations = listOf(chat),
                selectedConversationId = chat.id,
                showConversationList = false,
                isLoading = false,
                messages = earlier,
                window = TranscriptWindow(pages = listOf(page)),
                sourceMessageId = "m50000",
                draft = "Keep my draft",
                fresh = false,
            )
        var current by mutableStateOf(original)
        compose.setContent {
            GaiaTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ConversationTimeline(current, 0, {}, { action ->
                        if (action == ChatsAction.Page(TranscriptDirection.Latest)) {
                            current =
                                original.copy(
                                    sourceMessageId = null,
                                    messages = listOf(message(100000, "Latest release notes")),
                                    window = TranscriptWindow(latestRequest = 1),
                                )
                        }
                    })
                }
            }
        }
        compose.onNodeWithText("Cited source message").assertIsDisplayed()
        compose.onNodeWithText("New messages · Jump to latest").assertIsDisplayed()
        capture("history")
        compose.onNodeWithText("New messages · Jump to latest").performClick()
        compose.onNodeWithText("Latest release notes", substring = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals(original.draft, current.draft) }
    }

    @Test fun identicalCitationsExposeDistinctOrderedTargets() {
        val first = source.copy(title = "Release")
        val other = first.copy(conversationId = "framework", messageId = "migration")
        val opened = mutableListOf<ConversationSource>()
        compose.setContent {
            GaiaTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ConversationSources(listOf(first, other), opened::add)
                }
            }
        }
        compose.onNodeWithText("Source 1 of 2", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Source 2 of 2", substring = true).assertDoesNotExist()
        compose.onNodeWithText("+1 more").performClick()
        capture("same-title")
        compose.onNodeWithText("Source 2 of 2", substring = true).performClick()
        compose.onNodeWithText("Source 1 of 2", substring = true).performClick()
        compose.runOnIdle { assertEquals(listOf(other, first), opened) }
        compose.onNodeWithText("Fewer sources").performClick()
        compose.onNodeWithText("Source 2 of 2", substring = true).assertDoesNotExist()
    }

    @Test fun longSourceAtLargeTextSizeKeepsBothActionsReachable() {
        val cited = message(50000, "The decision and supporting notes. ".repeat(200)).copy(role = "user")
        val longSource = source.copy(title = "Android release review and testing notes ".repeat(8))
        val entry = SourcePreview(longSource, loading = false, message = cited)
        var opened = false
        var dismissed = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                GaiaTheme(darkTheme = false) {
                    SourcePreviewSheet(entry, { dismissed = true }, { opened = true })
                }
            }
        }
        compose.onNodeWithText("Open chat").assertIsDisplayed().performClick()
        compose.onNodeWithText("Back to answer").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertTrue(opened)
            assertTrue(dismissed)
        }
    }

    @Test fun sourcePreviewAndFreshIsolation() {
        val question = message(99999, "What did we decide about the Android release?").copy(role = "user")
        val answer = message(100000, "We agreed to run the tablet tests before publishing.").copy(conversationSources = listOf(source))
        val state =
            ChatsUiState(
                conversations = listOf(chat, chat.copy(id = source.conversationId)),
                selectedConversationId = chat.id,
                showConversationList = false,
                isLoading = false,
                messages = listOf(question, answer),
                fresh = false,
            )
        var preview by mutableStateOf<SourcePreview?>(null)
        var fresh by mutableStateOf(false)
        compose.setContent {
            GaiaTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ConversationTimeline(state.copy(fresh = fresh), 0, {}, { action ->
                        if (action is ChatsAction.Preview) {
                            val cited = message(50000, "Let’s wait for the tablet tests before publishing.").copy(role = "user")
                            preview = SourcePreview(checkNotNull(action.source), loading = false, message = cited)
                        }
                    })
                    preview?.let { SourcePreviewSheet(it, { preview = null }, {}) }
                }
            }
        }
        val label = "From Android release"
        compose.onNodeWithText(label, substring = true).assertIsDisplayed()
        capture("answer")
        compose.onNodeWithText(label, substring = true).performClick()
        compose.onNodeWithText("Open chat").assertIsDisplayed()
        capture("preview")
        compose.onNodeWithText("Back to answer").performClick()
        compose.onNodeWithText(label, substring = true).assertIsDisplayed()
        compose.runOnIdle { fresh = true }
        compose.onNodeWithText(label, substring = true).assertDoesNotExist()
    }

    private fun message(
        sequence: Int,
        text: String,
    ) = ConversationMessage(
        "m$sequence",
        sequence.toLong(),
        "assistant",
        null,
        listOf(RunContent("text", text = text)),
        "2026-12-21T15:00:00Z",
        chat.id,
    )

    @Test fun disposableServerSyncAndLongTranscript() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("continuityBridge")
        assumeTrue("Requires a disposable continuity bridge", bridge != null)
        val anchor = checkNotNull(args.getString("continuityAnchor"))
        runBlocking {
            val connection = NativeAcceptanceConnection.create(checkNotNull(bridge))
            try {
                val repository =
                    NetworkConversationRepository(
                        connection.retrofit.create(GaiaApi::class.java),
                        connection.retrofit.create(AssistantApi::class.java),
                    )
                val chats = repository.conversations()
                val own = chats.single { it.title == "Android testing" }
                val atlas = chats.single { it.title == "Atlas release journal" }
                check(atlas.messagePagingSupported == true && atlas.latestMessageSequence == 100000L)
                check(own.pinnedAt == null && own.pinRevision != null)
                val pinned = repository.pin(own.id, true, checkNotNull(own.pinRevision))
                try {
                    val confirmed = repository.conversations()
                    check(confirmed.single { it.id == own.id }.pinnedAt == pinned.pinnedAt)
                    exerciseServerPages(repository, atlas, confirmed, anchor)
                } finally {
                    val removed = repository.pin(own.id, false, checkNotNull(pinned.pinRevision))
                    check(removed.pinnedAt == null && removed.pinRevision != pinned.pinRevision)
                    check(repository.conversations().single { it.id == own.id }.pinnedAt == null)
                }
            } finally {
                connection.close()
            }
        }
    }

    private suspend fun exerciseServerPages(
        repository: NetworkConversationRepository,
        atlas: ConversationSummary,
        confirmed: List<ConversationSummary>,
        anchor: String,
    ) {
        val latest = repository.page(atlas.id, PageRequest())
        check(latest.atLatest && latest.messages.size == 50 && latest.messages.last().sequence == 100000L)
        val previous = repository.page(atlas.id, PageRequest(before = checkNotNull(latest.older)))
        check(previous.messages.last().sequence == 99950L)
        val next = repository.page(atlas.id, PageRequest(after = checkNotNull(previous.newer)))
        check(next.messages.map { it.id } == latest.messages.map { it.id })
        val earlier = repository.page(atlas.id, PageRequest(around = anchor))
        check(earlier.messages.single { it.id == anchor }.sequence == 50000L)
        var current by mutableStateOf(ChatsUiState(conversations = confirmed, isLoading = false))
        compose.setContent {
            GaiaTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    if (current.showConversationList) {
                        ConversationListPane(current) {}
                    } else {
                        ConversationTimeline(current, 0, {}, {})
                    }
                }
            }
        }
        compose.onNodeWithText("Android testing").assertIsDisplayed()
        capture("server-pins")
        compose.runOnIdle {
            current =
                current.copy(
                    messages = earlier.messages,
                    selectedConversationId = atlas.id,
                    showConversationList = false,
                    fresh = false,
                    sourceMessageId = anchor,
                    window = TranscriptWindow(listOf(earlier)),
                )
        }
        compose.onNodeWithText("Cited source message").assertIsDisplayed()
        compose.onNodeWithText("Jump to latest", substring = true).assertIsDisplayed()
        capture("server-50000")
        compose.runOnIdle {
            current =
                current.copy(
                    messages = latest.messages,
                    sourceMessageId = null,
                    window = TranscriptWindow(listOf(latest), latestRequest = 1),
                )
        }
        compose.onNodeWithText("Jump to latest", substring = true).assertDoesNotExist()
        capture("server-100000")
    }

    private fun capture(name: String) {
        compose.captureContinuity("continuity-$name")
    }
}

internal fun ComposeContentTestRule.captureContinuity(name: String) {
    if (InstrumentationRegistry.getArguments().getString("continuityScreenshots") != "true") return
    mainClock.advanceTimeBy(500)
    waitForIdle()
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.uiAutomation.waitForIdle(350, 5000)
    val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
    try {
        instrumentation.targetContext.cacheDir.resolve("$name.png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    } finally {
        bitmap.recycle()
    }
}
