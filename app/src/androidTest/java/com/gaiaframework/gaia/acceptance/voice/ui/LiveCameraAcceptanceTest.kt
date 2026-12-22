package com.gaiaframework.gaia

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.TextureView
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.core.view.descendants
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.RealtimeVoice
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceCaptionPreview
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.VoiceVideoFrame
import com.gaiaframework.gaia.core.ui.voice.LiveVoicePanel
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceSetup
import com.gaiaframework.gaia.feature.voice.VoiceUiState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class LiveCameraAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val arguments = InstrumentationRegistry.getArguments()
    private var review by mutableStateOf(VoiceReviewState())
    private var session by mutableStateOf(
        VoiceSessionState(
            live = true,
            sessionId = "local",
            connection = VoiceConnectionState.ACTIVE,
            captions =
                listOf(
                    VoiceCaption("a", "one", "assistant", "Use the blue dial.", 1, 0, 1, partial = true),
                    VoiceCaption("b", "two", "user", "What about this?", 1, 1, 1, partial = true),
                ),
        ),
    )

    private fun liveModel() =
        VoiceModel(
            "google:gemini-live-1",
            "Gemini Live 1",
            "google",
            "gemini-live-1",
            runtime = "live",
            protocolVersion = 1,
            websocketRoute = "/live",
            voices = listOf(RealtimeVoice("Fola", "Fola", null, null, null)),
            defaultVoice = "Fola",
            continuousVideo = true,
            configured = true,
        )

    @Test
    fun modelChoiceExplainsAvailableInputsBeforeStarting() {
        val live = liveModel()
        val duplex =
            live.copy(
                id = "google:gemini-live-duplex-1",
                displayName = "Gemini Live Duplex 1",
                providerModel = "gemini-live-duplex-1",
                textContext = false,
            )
        var state by mutableStateOf(VoiceUiState(loading = false))
        var started: VoiceSessionMode? = null
        compose.setContent {
            GaiaTheme(darkTheme = arguments.getString("dark") == "true", dynamicColor = false) {
                Surface(Modifier.fillMaxSize().testTag("call-panel")) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                        VoiceSetup(state, onAction = {
                            if (it is VoiceAction.SelectModel) state = state.copy(selectedModel = it.name)
                        }) { started = it }
                    }
                }
            }
        }
        compose.onNodeWithText("Start voice call").assertIsNotEnabled()
        compose.runOnIdle {
            state =
                state.copy(
                    models = listOf(live, duplex),
                    selectedProvider = live.provider,
                    selectedModel = live.providerModel,
                    selectedVoice = live.defaultVoice,
                )
        }
        compose.onNodeWithText("Speak, type", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("choice-picker-Model").performScrollTo().performClick()
        compose.onNodeWithTag("choice-${duplex.providerModel}").performClick()
        compose.awaitVoiceHostWindow("Model")
        val hint = compose.onNodeWithText("Typing is unavailable", substring = true)
        hint.performScrollTo()
        compose.waitUntil(5_000) { hint.isDisplayed() }
        hint.assertIsDisplayed()
        if (arguments.getString("liveCameraFixture") == "true") snapshot("setup")
        // The dismissed picker can still intercept pointer input on API 26.
        compose
            .onNodeWithText("Start voice call")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(VoiceSessionMode.Call, started) }
    }

    @Test
    fun switchingBetweenGptLiveModelsOnlyOffersCameraOnSupportedCalls() {
        val video =
            liveModel().copy(
                id = "openai:gpt-live-1.2",
                displayName = "GPT Live 1.2",
                provider = "openai",
                providerModel = "gpt-live-1.2",
                voices = listOf(RealtimeVoice("marin", "Marin", null, null, null)),
                defaultVoice = "marin",
                delegationModes = listOf("client", "responses"),
            )
        val audioOnly =
            video.copy(
                id = "openai:gpt-live-1.1",
                displayName = "GPT Live 1.1",
                providerModel = "gpt-live-1.1",
                continuousVideo = false,
            )
        var state by mutableStateOf(
            VoiceUiState(
                loading = false,
                models = listOf(video, audioOnly),
                selectedProvider = video.provider,
                selectedModel = video.providerModel,
                selectedVoice = video.defaultVoice,
            ),
        )
        compose.setContent {
            GaiaTheme {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                    VoiceSetup(state, onAction = {
                        if (it is VoiceAction.SelectModel) state = state.copy(selectedModel = it.name)
                    }) {}
                }
            }
        }

        val hint = compose.onNodeWithText("Camera sharing is optional", substring = true)
        hint.performScrollTo().assertIsDisplayed()
        for (model in listOf(audioOnly, video)) {
            compose.onNodeWithTag("choice-picker-Model").performScrollTo().performClick()
            compose.onNodeWithTag("choice-${model.providerModel}").performClick()
            compose.awaitVoiceHostWindow("Model")
            compose.runOnIdle { assertEquals(model.id, state.model?.id) }
            if (model.continuousVideo) hint.performScrollTo().assertIsDisplayed() else hint.assertDoesNotExist()
        }
    }

    @Test
    fun cameraAndTextAreIndependentAndConsentIsRequiredEvenForGrantedPermission() {
        show(compact = true)
        compose.onNodeWithContentDescription("Share camera").assertDoesNotExist()
        compose.onNodeWithText("Type to GAIA").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { session = session.copy(videoConnection = 4, textContext = false) }
        compose.onNodeWithText("Type to GAIA").assertDoesNotExist()
        compose.onNodeWithContentDescription("Attach images").assertDoesNotExist()
        compose.onNodeWithText("Use the blue dial.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("What about this?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Share camera").assertIsDisplayed().performClick()
        compose.onNodeWithText("Share your camera?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithContentDescription("Camera preview").assertDoesNotExist()
        compose.runOnIdle { session = session.copy(textContext = true) }
        compose.onNodeWithText("Type to GAIA").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Attach images").assertIsDisplayed()
        compose.onNodeWithContentDescription("Share camera").assertIsDisplayed()
        compose.runOnIdle { session = session.copy(connection = VoiceConnectionState.INTERRUPTED) }
        compose.onNodeWithContentDescription("Share camera").assertDoesNotExist()
        compose.onNodeWithText("End call").assertIsDisplayed()
    }

    /** Requires a selected, disposable AVD with synthetic front and rear cameras. No network or model calls. */
    @Test
    fun simulatedCameraStopsWhenPausedOrReconnected() {
        assumeTrue(arguments.getString("liveCameraFixture") == "true" && Build.HARDWARE.startsWith("ranchu"))
        grantAcceptancePermission(Manifest.permission.CAMERA)
        val sent = AtomicInteger()
        session = session.copy(videoConnection = 4, textContext = false)
        show { action ->
            if (action is VoiceControlAction.VideoFrame) {
                assertEquals(4L, action.connection)
                val jpeg = action.frame.bytes
                assertTrue(jpeg.size in 4..131_072)
                val image = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                assertTrue(maxOf(image.width, image.height) <= 768)
                sent.incrementAndGet()
            }
        }

        share()
        compose.waitUntil(20_000) { sent.get() >= 2 }
        compose.onNodeWithContentDescription("Camera preview").assertIsDisplayed()
        compose.onNodeWithText("Sharing rear camera").assertIsDisplayed()
        snapshot("rear")
        compose.onNodeWithContentDescription("Switch to front camera").performClick()
        compose.onNodeWithContentDescription("Camera preview").assertDoesNotExist()
        compose.onNodeWithText("Share your camera?").assertIsDisplayed()
        compose.onNodeWithText("Share camera").performClick()
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText("Sharing front camera").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Switch to rear camera").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithContentDescription("Share camera").assertIsDisplayed()
        share()
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText("Sharing rear camera").fetchSemanticsNodes().isNotEmpty()
        }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithContentDescription("Share camera").assertIsDisplayed()
        compose.onNodeWithContentDescription("Camera preview").assertDoesNotExist()

        val firstCount = sent.get()
        share(front = true)
        compose.waitUntil(20_000) { sent.get() > firstCount }
        compose.onNodeWithContentDescription("Stop sharing camera").performClick()
        compose.onNodeWithContentDescription("Camera preview").assertDoesNotExist()
        val secondCount = sent.get()
        share()
        compose.waitUntil(20_000) { sent.get() > secondCount }
        compose.runOnIdle { session = session.copy(videoConnection = 5) }
        compose.onNodeWithContentDescription("Share camera").assertIsDisplayed()
        compose.onNodeWithContentDescription("Camera preview").assertDoesNotExist()
    }

    @Test
    fun fullScreenSharingKeepsCallControlsAndBackStopsOnlyTheCamera() {
        assumeTrue(arguments.getString("liveCameraFixture") == "true" && Build.HARDWARE.startsWith("ranchu"))
        grantAcceptancePermission(Manifest.permission.CAMERA)
        var ended = false
        session = session.copy(videoConnection = 12)
        show(compact = true) { action ->
            when (action) {
                is VoiceControlAction.Microphone -> session = session.copy(muted = action.muted)
                is VoiceControlAction.Output -> session = session.copy(outputMuted = action.muted)
                VoiceControlAction.End -> ended = true
                else -> Unit
            }
        }
        share()
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText("Sharing rear camera").fetchSemanticsNodes().isNotEmpty()
        }
        val stage = compose.onNodeWithTag("voice-camera-stage").fetchSemanticsNode().boundsInRoot
        val preview = compose.onNodeWithContentDescription("Camera preview").fetchSemanticsNode().boundsInRoot
        assertTrue(preview.width > stage.width / 2 && preview.height > stage.height / 2)
        compose.onNodeWithContentDescription("Mute microphone").performClick()
        compose.onNodeWithContentDescription("Mute speaker").performClick()
        compose.onNodeWithContentDescription("Unmute microphone").assertIsDisplayed()
        compose.onNodeWithContentDescription("Unmute speaker").assertIsDisplayed()
        compose.onNodeWithContentDescription("Camera preview").assertIsDisplayed()
        snapshot("muted")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithContentDescription("Camera preview").assertDoesNotExist()
        compose.runOnIdle { assertTrue(!ended) }
        share()
        compose.onNodeWithContentDescription("End call").performClick()
        compose.onNodeWithContentDescription("Camera preview").assertDoesNotExist()
        compose.runOnIdle { assertTrue(ended) }
    }

    @Test
    fun aNewApprovalKeepsTheCameraUntilReviewThenStopsItBeforeOpeningActivity() {
        assumeTrue(arguments.getString("liveCameraFixture") == "true" && Build.HARDWARE.startsWith("ranchu"))
        grantAcceptancePermission(Manifest.permission.CAMERA)
        val task =
            RunRecovery(
                Run("calculator", "chat", RunStatus.RUNNING),
                latestSequence = 1,
                partialContent = emptyList(),
                pendingApproval = null,
            )
        val approval =
            PendingRunApproval(
                "approval",
                "Multiply numbers",
                Json.parseToJsonElement("""[{"providerCallId":"a","toolName":"calculator","summary":"Multiply numbers"}]"""),
            )
        val caption = "The latest camera caption should always show the newest words. ".repeat(4) + "Please review the calculation."
        review = VoiceReviewState(tasks = listOf(task))
        session = session.copy(videoConnection = 7, videoStreamFps = 30)
        var ended = false
        show { if (it == VoiceControlAction.End) ended = true }
        share()
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Sharing rear camera").fetchSemanticsNodes().isNotEmpty() }
        val action = compose.onNodeWithText("Stop sharing to review")
        action.assertDoesNotExist()
        compose.runOnIdle {
            session = session.copy(captionPreviews = listOf(VoiceCaptionPreview("stream", "assistant", caption)))
            review = review.copy(tasks = listOf(task.copy(pendingApproval = approval)))
        }
        action.assertIsDisplayed()
        compose.onNodeWithContentDescription("Camera preview").assertIsDisplayed()
        snapshot("review")
        val viewport = compose.onNodeWithTag("voice-camera-caption", useUnmergedTree = true).assertIsDisplayed()
        val text = compose.onNode(hasAnyAncestor(hasTestTag("voice-camera-caption")) and hasText(caption), useUnmergedTree = true)
        assertTrue(text.getUnclippedBoundsInRoot().bottom <= viewport.getUnclippedBoundsInRoot().bottom)
        action.performClick()
        compose.onNodeWithContentDescription("Camera preview").assertDoesNotExist()
        compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
        compose.onNodeWithText("Approve").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Close activity").performClick()
        compose.onNodeWithContentDescription("Share camera").assertIsDisplayed()
        compose.runOnIdle { assertTrue(!ended) }
    }

    @Test
    fun nativePreviewAndAvcStreamMoveIndependently() {
        assumeTrue(arguments.getString("liveCameraFixture") == "true" && Build.HARDWARE.startsWith("ranchu"))
        grantAcceptancePermission(Manifest.permission.CAMERA)
        val fps = arguments.getString("cameraFps")?.toInt() ?: 30
        val sent = mutableListOf<VoiceVideoFrame.H264>()
        val preview = mutableSetOf<Long>()
        session = session.copy(videoConnection = 7, videoStreamFps = fps)
        show { action ->
            if (action is VoiceControlAction.VideoFrame) {
                val frame = action.frame
                assertTrue("The synthetic AVC camera fell back to JPEG", frame is VoiceVideoFrame.H264)
                sent.add(frame as VoiceVideoFrame.H264)
            }
        }
        share()
        compose.waitUntil(20_000) { compose.runOnIdle { sent.isNotEmpty() } }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val start = SystemClock.elapsedRealtime()
        val initial = compose.runOnIdle { sent.size }
        val window = compose.onNodeWithTag("voice-camera-stage").fetchSemanticsNode().root as ViewRootForTest
        val finder = compose.runOnIdle { (window.view.rootView as ViewGroup).descendants.filterIsInstance<TextureView>().first() }
        val callback =
            object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    finder.surfaceTexture?.let { preview.add(it.timestamp) }
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        instrumentation.runOnMainSync { Choreographer.getInstance().postFrameCallback(callback) }
        compose.waitUntil(8_000) { SystemClock.elapsedRealtime() - start >= 4_000 }
        instrumentation.runOnMainSync { Choreographer.getInstance().removeFrameCallback(callback) }
        val elapsed = SystemClock.elapsedRealtime() - start
        val current = compose.runOnIdle { sent.size }
        Log.i("GaiaCameraFixture", "target=$fps elapsedMs=$elapsed texture=${preview.size} encoded=${current - initial}")
        compose.onNodeWithContentDescription("Stop sharing camera").performClick()
        compose.onNodeWithContentDescription("Camera preview").assertDoesNotExist()
        assertTrue(preview.size >= 8)
        assertTrue(current - initial >= 8)
        assertTrue(sent.first().keyFrame && sent.first().sequence == 0)
        assertTrue("Missing periodic IDRs for recovery", sent.count { it.keyFrame } >= 2)
        assertTrue(sent.all { it.bytes.size in 5..131_072 })
        assertTrue(sent.zipWithNext().all { (a, b) -> b.timestampMs > a.timestampMs && b.sequence == a.sequence + 1 })
        if (arguments.getString("exportSyntheticAvc") == "true") {
            File(instrumentation.targetContext.cacheDir, "test-camera.h264").outputStream().use { out ->
                sent.forEach { out.write(it.bytes) }
            }
        }
    }

    private fun show(
        compact: Boolean = false,
        onControl: (VoiceControlAction) -> Unit = {},
    ) {
        compose.setContent {
            GaiaTheme(darkTheme = arguments.getString("dark") == "true", dynamicColor = false) {
                val bounds = if (compact) Modifier.widthIn(max = 320.dp).heightIn(max = 320.dp) else Modifier
                Surface(bounds.fillMaxSize().testTag("call-panel")) {
                    LiveVoicePanel(
                        session,
                        review,
                        onControl,
                        {},
                        Modifier.fillMaxSize().padding(20.dp),
                        scrollContent = true,
                    )
                }
            }
        }
    }

    private fun share(front: Boolean = false) {
        compose.onNodeWithContentDescription("Share camera").performClick()
        compose.onNodeWithText(if (front) "Front camera" else "Rear camera").performScrollTo().performClick()
        compose.onNodeWithText("Share camera").performClick()
    }

    private fun snapshot(name: String) {
        val tag = if (name == "setup") "call-panel" else "voice-camera-stage"
        val image =
            if (Build.VERSION.SDK_INT < 28 && name != "setup") {
                // Compose cannot capture dialog windows on API 26 and 27. This fixture runs only on a synthetic emulator.
                checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            } else {
                compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
            }
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "live-$name.png")
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
