package com.gaiaframework.gaia.core.ui.companion

import android.graphics.Bitmap
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.view.allViews
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.domain.companion.CompanionService
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.BackgroundCompanion
import com.gaiaframework.gaia.core.model.ChatCompanion
import com.gaiaframework.gaia.core.model.CompanionPreferences
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.SourceSheetFixtureActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class CompanionPreviewTest {
    @get:Rule
    val compose = createAndroidComposeRule<SourceSheetFixtureActivity>()

    @Test
    fun settingsPreviewAndMasterSwitch() {
        var prefs by mutableStateOf(CompanionPreferences(text = ChatCompanion.Expressive, background = BackgroundCompanion.Important))
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.padding(vertical = 36.dp)) {
                        CompanionOptions(prefs, { prefs = it }) {}
                    }
                }
            }
        }
        compose.onNodeWithText("Lively").performClick()
        compose.waitForIdle()
        capture("settings", 3900)
        if (InstrumentationRegistry.getArguments().getString("record") == "true") android.os.SystemClock.sleep(16000)
        compose.onNodeWithText("Enable AI Companion").performClick()
        compose.onNodeWithText("Animation style").assertDoesNotExist()
    }

    @Test
    fun animatedSurfaceAndCompactCall() {
        if (InstrumentationRegistry.getArguments().getString("capture") != "true") return
        val ready = AtomicBoolean()
        val fixture = CompanionCallFixture()
        compose.setContent {
            val scope = rememberCoroutineScope()
            val controller =
                remember {
                    CompanionController(fixture, fixture, { error("No network") }, scope)
                }
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.padding(horizontal = 18.dp, vertical = 44.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text("AI Companion", style = MaterialTheme.typography.headlineSmall)
                        CompanionAvatar(fixture.prefs, Performance(preview = true), Modifier.size(230.dp), ready::set)
                        Text("Voice call", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium)
                        val session by fixture.state.collectAsState()
                        CompactCall(controller, session, fixture.prefs, Modifier) {}
                        Text("Background task", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium)
                        val run = Run("task", "chat", RunStatus.WAITING_FOR_APPROVAL)
                        BackgroundTask(Work(run), fixture.prefs, Modifier, {}, {})
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 24000) { ready.get() }
        capture("calling", 500)
        capture("calling-next", 4300)
        compose.onNodeWithText("Voice call  0:18").assertExists()
    }

    @Test
    fun disabledAndStillModesKeepWebViewsOutOfTheComposition() {
        var prefs by mutableStateOf(CompanionPreferences(enabled = false))
        compose.setContent { CompanionAvatar(prefs, Performance(), Modifier.size(120.dp)) }

        fun assertNoRenderer() {
            compose.runOnIdle {
                val views = compose.activity.window.decorView.allViews
                assertFalse(views.any { it is WebView })
            }
        }
        assertNoRenderer()
        compose.runOnIdle { prefs = CompanionPreferences(still = true) }
        assertNoRenderer()
        compose.runOnIdle { prefs = CompanionPreferences() }
        compose.runOnIdle { prefs = CompanionPreferences(enabled = false) }
        assertNoRenderer()
    }

    @Test
    fun minimizingMovesTheControlsAndRestoringPreservesTheCall() {
        val fixture = CompanionCallFixture()
        var minimized by mutableStateOf(false)
        compose.setContent {
            val scope = rememberCoroutineScope()
            val controller =
                remember {
                    CompanionController(fixture, fixture, { error("No network") }, scope)
                }
            CompositionLocalProvider(LocalCompanion provides controller) {
                Box(Modifier.fillMaxSize()) {
                    val session by fixture.state.collectAsState()
                    if (!minimized) VoiceCompanion(session)
                    CompanionOverlay({ error("Standalone call") }, { minimized = false })
                }
            }
        }
        compose.onNodeWithText("AI Companion").assertExists()
        compose.onNodeWithContentDescription("Return to call").assertDoesNotExist()
        repeat(3) {
            compose.runOnIdle { minimized = true }
            compose.onNodeWithText("AI Companion").assertDoesNotExist()
            compose.onNodeWithText("Voice call  0:18").assertExists()
            compose.onNodeWithContentDescription("Return to call").performClick()
            compose.onNodeWithText("AI Companion").assertExists()
            compose.onNodeWithContentDescription("End call").assertDoesNotExist()
            assertEquals(VoiceConnectionState.ACTIVE, fixture.state.value.connection)
        }
        compose.runOnIdle { minimized = true }
        compose.onNodeWithContentDescription("End call").performClick()
        assertEquals(VoiceConnectionState.IDLE, fixture.state.value.connection)
        compose.onNodeWithContentDescription("Return to call").assertDoesNotExist()
    }

    @Test
    fun minimizedCallAndApprovalsDeferTheUnseenCompletionTimer() {
        val fixture = CompanionCallFixture()
        lateinit var controller: CompanionController
        compose.setContent {
            val scope = rememberCoroutineScope()
            controller = remember { CompanionController(fixture, fixture, { error("No network") }, scope) }
            CompositionLocalProvider(LocalCompanion provides controller) {
                CompanionOverlay({}, {})
            }
        }
        compose.onNodeWithContentDescription("End call").assertExists()
        compose.runOnIdle {
            controller.change(fixture.prefs.copy(still = true, background = BackgroundCompanion.All))
            val previous = controller.now - 20_000
            controller.tasks.add(Work(Run("one", "a", RunStatus.WAITING_FOR_APPROVAL)))
            controller.tasks.add(Work(Run("two", "b", RunStatus.COMPLETED), ended = previous))
            controller.tasks.add(Work(Run("three", "c", RunStatus.RUNNING), started = previous))
            assertNull(controller.tasks[1].shownAt)
        }
        compose.onNodeWithContentDescription("End call").performClick()
        compose.onNodeWithText("Waiting for approval").assertExists()
        compose.runOnIdle { assertNull(controller.tasks[1].shownAt) }
        compose.onNodeWithContentDescription("Dismiss task update").performClick()
        compose.onNodeWithText("Response ready").assertExists()
        compose.runOnIdle { assertNotNull(controller.tasks.first().shownAt) }
        compose.onNodeWithContentDescription("Dismiss task update").performClick()
        compose.onNodeWithText("Working on your request").assertExists()
    }

    @Test
    fun restoringAChatDoesNotAdvertiseItOverItselfOrRepeatAViewedCompletion() {
        val fixture = CompanionCallFixture()
        fixture.state.value = VoiceSessionState()
        lateinit var controller: CompanionController
        var departing by mutableStateOf(true)
        var arriving by mutableStateOf(false)
        var run by mutableStateOf(Run("run", "chat", RunStatus.WAITING_FOR_APPROVAL))
        compose.setContent {
            val scope = rememberCoroutineScope()
            controller = remember { CompanionController(fixture, fixture, { error("No network") }, scope) }
            CompositionLocalProvider(LocalCompanion provides controller) {
                if (departing) CompanionConversation("chat", listOf(run), "run", false, false)
                if (arriving) CompanionConversation("chat", listOf(run), "run", false, false)
                CompanionOverlay({}, {})
            }
        }
        compose.runOnIdle {
            controller.change(CompanionPreferences(still = true, text = ChatCompanion.Activity, background = BackgroundCompanion.All))
            checkNotNull(controller.capture()).admit(run, true)
        }
        compose.onNodeWithText("Open chat").assertDoesNotExist()
        compose.runOnIdle { arriving = true }
        compose.runOnIdle { departing = false }
        compose.onNodeWithText("Open chat").assertDoesNotExist()
        compose.runOnIdle { arriving = false }
        compose.onNodeWithText("Open chat").assertExists()
        compose.runOnIdle { arriving = true }
        compose.onNodeWithText("Open chat").assertDoesNotExist()
        compose.runOnIdle { run = run.copy(status = RunStatus.COMPLETED) }
        compose.onNodeWithText("Open chat").assertDoesNotExist()
        compose.runOnIdle { arriving = false }
        compose.onNodeWithText("Open chat").assertDoesNotExist()
    }

    private fun capture(
        label: String,
        wait: Long,
    ) {
        if (InstrumentationRegistry.getArguments().getString("capture") != "true") return
        val test = InstrumentationRegistry.getInstrumentation()
        android.os.SystemClock.sleep(wait)
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        android.os.SystemClock.sleep(180)
        val screenshot = test.uiAutomation.takeScreenshot()
        test.targetContext.openFileOutput("$label.png", 0).use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        screenshot.recycle()
    }
}

internal class CompanionCallFixture :
    CompanionService,
    VoiceSessions {
    val prefs = CompanionPreferences(auto = true)
    override val state =
        MutableStateFlow(
            VoiceSessionState(connection = VoiceConnectionState.ACTIVE, durationSeconds = 18, live = true, outputLevel = 0.34f),
        )

    override suspend fun load() = prefs

    override fun save(preferences: CompanionPreferences) = Unit

    override suspend fun decide(
        voice: Boolean,
        id: String,
        request: JsonObject,
    ): JsonObject = error("No network")

    override fun start(configuration: VoiceSessionConfiguration) = Unit

    override fun setMuted(muted: Boolean) = Unit

    override fun setOutputMuted(muted: Boolean) = Unit

    override fun setRecording(enabled: Boolean) = Unit

    override suspend fun sendText(text: String) = Unit

    override fun stop() {
        state.value = VoiceSessionState()
    }

    override suspend fun exportTranslationAudio(): MediaExport = error("No audio")
}
