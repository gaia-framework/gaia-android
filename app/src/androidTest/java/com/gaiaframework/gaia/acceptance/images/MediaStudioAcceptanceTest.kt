package com.gaiaframework.gaia

import android.content.ClipboardManager
import android.graphics.Bitmap
import android.util.Base64
import android.view.View
import android.webkit.WebView
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.ImageMediaRepository
import com.gaiaframework.gaia.core.domain.features.MediaCreationRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.domain.features.OriginalImage
import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.GenerationCapabilities
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.GenerationRequest
import com.gaiaframework.gaia.core.model.LayerDocumentRequest
import com.gaiaframework.gaia.core.model.LibraryUpload
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.ui.LayerCanvas
import com.gaiaframework.gaia.core.ui.LayerInput
import com.gaiaframework.gaia.core.ui.LocalImageMediaRepository
import com.gaiaframework.gaia.core.ui.LocalOpenSavedMedia
import com.gaiaframework.gaia.core.ui.LocalVideoMediaRepository
import com.gaiaframework.gaia.core.ui.supportsLayerEditor
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationTimeline
import com.gaiaframework.gaia.feature.media.MediaCreationViewModel
import com.gaiaframework.gaia.feature.media.MediaScreen
import com.gaiaframework.gaia.feature.media.MediaViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MediaStudioAcceptanceTest {
    @get:Rule val compose = createComposeRule()
    private val item = MediaItem("video-1", "Example.mp4", "video", null, null, status = "ready")
    private val library =
        object : MediaRepository {
            override suspend fun mediaPage(
                query: String?,
                type: String?,
                cursor: String?,
                oldestFirst: Boolean,
            ) = MediaPage(emptyList())

            override suspend fun media(id: String) = item

            override suspend fun removeFromLibrary(id: String) = Unit

            override suspend fun delete(id: String) = Unit

            override suspend fun export(id: String) = error("No export expected")

            override suspend fun clearPrivateState() = Unit
        }

    @Test
    fun musicToolPlaysFromTheLibraryWhenToolDetailsAreHidden() {
        var queries = 0
        val media =
            object : MediaRepository by library {
                override suspend fun media(id: String): MediaItem {
                    assertEquals("track", id)
                    if (++queries == 1) error("Transient playback failure")
                    return item.copy(id = id, type = "audio", mimeType = "audio/wav", previewUrl = silentWave())
                }
            }
        val tool =
            RunContent(
                "tool_invocation",
                functionName = "generate_music",
                status = "completed",
                displayResult = Json.parseToJsonElement("""{"audio":[{"type":"audio","mediaId":"track"}]}"""),
            )
        val state =
            ChatsUiState(
                selectedConversationId = "fixture",
                showToolInvocations = false,
                messages = listOf(ConversationMessage("a", 1, "assistant", "GAIA", listOf(tool), null, "fixture")),
            )
        var opened: String? = null
        compose.setContent {
            CompositionLocalProvider(LocalVideoMediaRepository provides media, LocalOpenSavedMedia provides { opened = it }) {
                MusicTestHost { ConversationTimeline(state, 0, {}, {}) }
            }
        }
        compose.onNodeWithText("Generated music").assertExists()
        musicScreen("chat-ready")
        compose.onNodeWithText("Play audio").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Retry playback")).fetchSemanticsNodes().isNotEmpty() }
        musicScreen("chat-failure")
        compose.onNodeWithText("Retry playback").performClick()
        waitForTrackPosition(100f)
        compose.onNodeWithContentDescription("Pause audio").performClick()
        compose.onNodeWithContentDescription("Track position").performSemanticsAction(SemanticsActions.SetProgress) { it(7_000f) }
        waitForTrackPosition(7_000f)
        musicScreen("music-chat")
        compose.onNodeWithContentDescription("Play audio").performClick()
        waitForTrackPosition(7_100f)
        compose.onNodeWithContentDescription("Close audio player").performClick()
        compose.onNodeWithText("Music details").performClick()
        assertEquals("track", opened)
        assertEquals(2, queries)
    }

    @Test
    fun musicNotificationOpensSongDetailsAndKeepsTheOriginalPrompt() {
        val track =
            item.copy(
                id = "song",
                type = "audio",
                name = "recording.wav",
                mimeType = "audio/wav",
                format = "wav",
                durationSeconds = 65.0,
                fileSize = 6_298_625,
                generationModel = "fixture/music",
                music = true,
                editable = true,
                songTitle = "Amber Sky",
                songText = "Hello dawn",
                prompt = "A quiet acoustic waltz with a classical guitar and mellow keys.",
            )
        val media =
            object : MediaRepository by library {
                override suspend fun media(id: String) = track.also { assertEquals(it.id, id) }
            }
        val base = "https://gaia.example/"
        val route = trustedGaiaWebRoute(base + "library?music=song", base) as GaiaRoute.MediaItem
        val model = compose.runOnIdle { MediaViewModel(media) }
        val studio = compose.runOnIdle { MediaCreationViewModel(MusicFixture(track), media) }
        compose.setContent { MusicTestHost { MediaScreen(model, route.id, studio) } }

        compose.onNodeWithText("Music details").assertExists()
        compose.onNodeWithText("Amber Sky").assertExists()
        compose.onNodeWithText(checkNotNull(track.prompt)).assertExists()
        musicScreen("music-details")
        compose.onNodeWithText("Edit song").performScrollTo().performClick()
        compose.onNodeWithText("What should change?").assertExists()
        compose.onNodeWithText("Generate music").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Remove selected track").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithContentDescription("Remove selected track").assertDoesNotExist()
        compose.onNodeWithText("What should change?").performScrollTo().performTextInput("Add strings")
        compose.onNodeWithText("Generate music").assertIsNotEnabled()
        closeSoftKeyboard()
        compose.onNodeWithText("Close").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("What should change?").assertDoesNotExist()
    }

    @Test fun musicDialogUsesASavedInstrumentalAndEditsTheGeneratedSong() {
        val reference =
            item.copy(
                id = "recording",
                name = "Piano.wav",
                type = "audio",
                mimeType = "audio/wav",
                format = "wav",
                durationSeconds = 57.0,
                fileSize = 2_895_664,
            )
        val media =
            object : MediaRepository by library {
                override suspend fun mediaPage(
                    query: String?,
                    type: String?,
                    cursor: String?,
                    oldestFirst: Boolean,
                ) = MediaPage(if (type == "audio") listOf(reference) else emptyList())
            }
        val fixture = MusicFixture(reference)
        val model = compose.runOnIdle { MediaViewModel(media) }
        val studio = compose.runOnIdle { MediaCreationViewModel(fixture, media) }
        compose.setContent { MusicTestHost { MediaScreen(model, creation = studio) } }
        compose.onNodeWithText("Create music").performClick()
        compose.onNodeWithText("Describe the music").assertExists()
        musicScreen("music")
        chooseAudioReference()
        musicScreen("references")
        compose.onNodeWithText("Generate music").assertIsNotEnabled()
        compose.onNodeWithText("Upload instrumental").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("choice-picker-Saved instrumental").performScrollTo().performClick()
        compose.onNodeWithText("Piano.wav").performClick()
        musicScreen("selected")
        compose.onNodeWithText("WAV").performScrollTo().performClick()
        compose
            .onNodeWithText("Describe the music")
            .performScrollTo()
            .performClick()
            .performTextInput("Sunrise")
        compose.onNodeWithText("Generate music").assertIsEnabled()
        removeAndReselectTrack()
        compose.onNodeWithText("Generate music").assertIsEnabled().performClick()
        compose.onNodeWithText("Music saved").assertExists()
        compose.onNodeWithText("Amber Sky").assertExists()
        compose.onNodeWithText("Play audio").assertExists()
        compose.onNodeWithText("Show song text").performScrollTo().performClick()
        compose.onNodeWithText("Hello dawn").assertExists()
        musicScreen("result")
        assertEquals(GenerationRequest("fixture/music", "Sunrise", format = "wav", referenceMediaId = "recording"), fixture.last)
        compose.onNodeWithText("Edit song").performScrollTo().performClick()
        musicScreen("edit")
        compose.onNodeWithText("What should change?").performScrollTo().performTextInput("Softer")
        generateMusicAfterTyping()
        compose.onNodeWithText("Done").assertIsDisplayed().performClick()
        assertEquals(GenerationRequest("fixture/music", "Softer", format = "mp3", editMediaId = "track"), fixture.last)
    }

    @Test
    fun musicUploadChecksThePickedWaveAndUsesItsSavedReference() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "media_exports").also { it.mkdirs() }
        val file = File.createTempFile("piano", ".wav", directory)
        try {
            file.writeBytes(Base64.decode(silentWave().substringAfter(','), Base64.DEFAULT))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val pending = CompletableDeferred<MediaItem>()
            val saved = item.copy(id = "saved", name = "Intro.wav", type = "audio", mimeType = "audio/wav", durationSeconds = 12.0)
            val fixture = MusicFixture(saved, uploadResult = pending)
            val model = compose.runOnIdle { MediaViewModel(library) }
            val studio = compose.runOnIdle { MediaCreationViewModel(fixture, library) }
            val picker = InstrumentalPicker(uri)
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                    MusicTestHost { MediaScreen(model, creation = studio) }
                }
            }

            compose.onNodeWithText("Create music").performClick()
            chooseAudioReference()
            compose.onNodeWithText("Upload instrumental").performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Uploading audio…")).fetchSemanticsNodes().isNotEmpty() }
            musicScreen("uploading")
            pending.complete(saved)
            compose.onNodeWithText("Intro.wav").performScrollTo().assertIsDisplayed()
            musicScreen("uploaded")
            compose.onNodeWithText("Describe the music").performScrollTo().performTextInput("Guitar variation")
            generateMusicAfterTyping()
            assertEquals("saved", fixture.last?.referenceMediaId)
            compose.onNodeWithText("Done").performClick()
        } finally {
            file.delete()
        }
    }

    @Test
    fun musicKeepsThePromptOnFailureAndReportsBackgroundProgress() {
        val song = item.copy(id = "song", type = "audio", music = true, songTitle = "Amber Sky", durationSeconds = 65.0)
        val media =
            object : MediaRepository by library {
                override suspend fun mediaPage(
                    query: String?,
                    type: String?,
                    cursor: String?,
                    oldestFirst: Boolean,
                ) = MediaPage(listOf(song))
            }
        val pending = CompletableDeferred<Unit>()
        var attempts = 0
        val fixture =
            MusicFixture(song, includeOtherModels = true) {
                if (++attempts == 1) error("Interrupted")
                pending.await()
            }
        val model = compose.runOnIdle { MediaViewModel(media) }
        val studio = compose.runOnIdle { MediaCreationViewModel(fixture, media) }
        compose.setContent { MusicTestHost { MediaScreen(model, creation = studio) } }
        musicScreen("library")
        compose.onNodeWithText("Create music").performClick()
        compose.onNodeWithText("Describe the music").performScrollTo().performTextInput("Dawn")
        // Wait for the system keyboard before tapping. Both the button position and
        // the dialog height change independently of the Compose test clock.
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.waitForIdle(500, 5_000)
        compose.onNodeWithText("Generate music").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, attempts) }
        val failure = compose.onNodeWithText("Generation could not be confirmed.", substring = true)
        automation.waitForIdle(500, 5_000)
        failure.assertIsDisplayed()
        musicScreen("generation-failure")
        val prompt = compose.onNodeWithText("Dawn")
        prompt.performScrollTo().performTouchInput { click() }
        automation.waitForIdle(500, 5_000)
        failure.assertDoesNotExist()
        prompt.assertIsDisplayed()
        musicScreen("correcting")
        prompt.performTextReplacement("Dawn with cello")
        failure.assertDoesNotExist()
        compose.onNodeWithText("Dawn with cello").assertIsDisplayed()
        musicScreen("corrected")
        compose.onNodeWithText("Generate music").performClick()
        compose.onNodeWithText("Generating music…").assertExists()
        musicScreen("generating")
        compose.onNodeWithText("Continue in library").performClick()
        compose.onNodeWithText("Create music").assertIsNotEnabled()
        compose.onNodeWithText("Generating music…").assertExists()
        musicScreen("background")
        pending.complete(Unit)
        compose.onNodeWithText("Saved to your library.").assertExists()
        compose.onNodeWithText("Create music").assertIsEnabled()
        assertEquals("Dawn with cello", fixture.last?.prompt)
        assertEquals(2, attempts)
    }

    @Test fun videoDialogSubmitsTheCatalogModelAndCreatesANotification() {
        var submitted: GenerationRequest? = null
        var notified: String? = null
        val fixture =
            object : StudioFixture() {
                override suspend fun models(kind: String) =
                    listOf(GenerationModel("fixture/" + kind, "Fixture model", "Fixture", GenerationCapabilities()))

                override suspend fun generate(
                    kind: String,
                    request: GenerationRequest,
                ): List<MediaItem> {
                    submitted = request
                    return listOf(item.copy(type = kind))
                }

                override suspend fun notifyVideo(
                    mediaId: String?,
                    preview: String,
                ) {
                    notified = mediaId
                }

                override suspend fun describe(uri: String): LibraryUpload = error("No selection expected")

                override suspend fun upload(file: LibraryUpload): MediaItem = error("No upload expected")

                override suspend fun layerDocument(request: LayerDocumentRequest): String = error("No document expected")
            }
        val model = compose.runOnIdle { MediaViewModel(library) }
        val studio = compose.runOnIdle { MediaCreationViewModel(fixture, library) }
        compose.setContent { MaterialTheme { MediaScreen(model, creation = studio) } }
        compose.onNodeWithText("Create video").performClick()
        compose.onNodeWithText("Prompt").performScrollTo().performTextInput("Orbit the subject")
        compose.onNodeWithText("Generate video").assertIsEnabled().performClick()
        compose.waitUntil(10000) { notified == item.id }
        assertEquals("fixture/video", submitted?.model)
        assertEquals("Orbit the subject", submitted?.prompt)
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Create image").performClick()
        compose.onNodeWithText("Prompt").performScrollTo().performTextInput("A golden circle")
        compose.onNodeWithText("Generate image").assertIsEnabled().performClick()
        compose.waitUntil(10000) { submitted?.model == "fixture/image" }
    }

    @Test fun uploadedImageOffersGuidanceOnlyOnDesignModelsAndDoesNotSubmitUntilConfirmed() {
        val source = item.copy(type = "image", name = "Card.png", mimeType = "image/png", origin = "uploaded")
        val images =
            object : MediaRepository by library {
                override suspend fun media(id: String) = source
            }
        var submitted: LayerDocumentRequest? = null
        val creator =
            object : MediaCreationRepository by MusicFixture(source) {
                override suspend fun models(kind: String) =
                    if (kind == "image") {
                        listOf(
                            GenerationModel("fixture/text", "Ideogram 3.0", "Ideogram", GenerationCapabilities(layerization = "text")),
                            GenerationModel("fixture/design", "Ideogram 4.6", "Ideogram", GenerationCapabilities(layerization = "design")),
                        )
                    } else {
                        emptyList()
                    }

                override suspend fun layerDocument(request: LayerDocumentRequest): String {
                    submitted = request
                    error("No visible text in this fixture")
                }
            }
        val browse = compose.runOnIdle { MediaViewModel(images) }
        val studio = compose.runOnIdle { MediaCreationViewModel(creator, images) }
        compose.setContent { GaiaTheme { MediaScreen(browse, source.id, studio) } }
        compose.onNodeWithText("Edit layers").performScrollTo().performClick()
        if (!supportsLayerEditor()) {
            compose.onNodeWithText("Update Android System WebView to use the layer editor.").assertExists()
            compose.onNodeWithText("Prepare layers").assertDoesNotExist()
            return
        }
        compose.onNodeWithText("Ideogram 4.6").assertExists()
        if (InstrumentationRegistry.getArguments().getString("captureLayerSetup") == "true") {
            captureStudioScreen("qa-layer-setup.png")
        }
        compose.onNodeWithText("Editable text").performScrollTo().performClick()
        compose.onNodeWithText("Objects to separate (optional)").performScrollTo().performTextInput("Keep the sailboat separate")
        closeSoftKeyboard()
        compose.onNodeWithTag("choice-picker-Layer model").performScrollTo().performClick()
        compose.onNodeWithText("Ideogram 3.0").performClick()
        compose.onNodeWithText("Editable text").assertDoesNotExist()
        compose.onNodeWithText("Objects to separate (optional)").assertDoesNotExist()
        assertEquals(null, submitted)
        compose.onNodeWithText("Prepare layers").performClick()
        compose.waitUntil(5_000) { submitted != null }
        assertEquals(LayerDocumentRequest(source.id, model = "fixture/text"), submitted)
        compose.onNodeWithText("Could not prepare editable layers.", substring = true).assertExists()
    }

    @Test fun layerHostOpensTheSceneAndSendsDirtyStateThroughItsRestrictedBridge() {
        var dirty = false
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 60">
                <rect id="object" width="20" height="30" fill="#aaaaaa" textLength="42"/>
                <circle id="glow" cx="5" cy="5" r="2" fill="#ffffff"/>
                <text textLength="42" lengthAdjust="spacingAndGlyphs">Dawn</text>
                <text textLength="-1" lengthAdjust="invalid">Sample</text>
                <text><tspan textLength="12.5px">Sun</tspan><tspan textLength="25%">Moon</tspan></text>
                <text textLength="0">Zero</text>
                <text textLength="1e999">Overflow</text>
                <text textLength="12em">Unsupported unit</text></svg>"""
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val roomFixture = InstrumentationRegistry.getArguments().getString("roomFixture") == "true"
        val afterlight = InstrumentationRegistry.getArguments().getString("afterlightFixture") == "true"
        val filename = if (afterlight) "qa-afterlight.svg" else "qa-room.svg"
        val document = if (roomFixture) File(instrumentation.targetContext.filesDir, filename).readText() else svg
        if (roomFixture) {
            openLibraryEditor(document, afterlight)
        } else {
            compose.setContent {
                MaterialTheme { LayerCanvas(LayerInput("fixture", "scene.png", document, "{}"), {}, { dirty = it }, { _, _ -> }) }
            }
        }
        if (!supportsLayerEditor()) {
            compose.onNodeWithText("Update Android System WebView to use the layer editor.").assertExists()
            return
        }
        var web: WebView? = null
        onView(isAssignableFrom(WebView::class.java)).check { view: View?, error ->
            if (error != null) throw error
            web = view as WebView
        }

        fun javascript(source: String): String? {
            val finished = CountDownLatch(1)
            var result: String? = null
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                web!!.evaluateJavascript(source) {
                    result = it
                    finished.countDown()
                }
            }
            check(finished.await(10, TimeUnit.SECONDS))
            return result
        }
        compose.waitUntil(20000) { (javascript("document.getElementById('layer')?.options.length")?.toIntOrNull() ?: 0) >= 2 }
        if (!roomFixture) {
            val attributes =
                """
                (() => {
                    const svg = window.gaiaLayers.snapshot().svg;
                    const doc = new DOMParser().parseFromString(svg, 'image/svg+xml');
                    const text = doc.querySelectorAll('text');
                    const spans = doc.querySelectorAll('tspan');
                    return doc.querySelectorAll('[textLength]').length === 3
                        && text[0].getAttribute('textLength') === '42'
                        && spans[0].getAttribute('textLength') === '12.5px'
                        && spans[1].getAttribute('textLength') === '25%'
                        && text[0].getAttribute('lengthAdjust') === 'spacingAndGlyphs'
                        && !text[1].hasAttribute('lengthAdjust');
                })()
                """.trimIndent()
            assertEquals("true", javascript(attributes))
        } else {
            compose.waitUntil(15_000) { javascript("document.getElementById('picture')?.naturalWidth > 0") == "true" }
            val linkRoomLayers =
                """
                (() => {
                    const list = document.getElementById('layer');
                    const choose = label => {
                        const option = Array.from(list.options).find(it => it.text.toLowerCase() === label);
                        if (!option) return false;
                        list.value = option.value;
                        list.dispatchEvent(new Event('change'));
                        return true;
                    };
                    const labels = Array.from(list.options, option => option.text.toLowerCase());
                    if (labels.includes('subject lamp')) return false;
                    if (labels.includes('afterlight') && !choose('afterlight')) return false;
                    if (!choose(labels.includes('pendant lamp') ? 'pendant lamp' : 'layer lamp')) return false;
                    document.getElementById('link').click();
                    if (!choose('lamp glow')) return false;
                    const x = document.getElementById('x');
                    x.value = '12';
                    x.dispatchEvent(new Event('change'));
                    const linked = Object.values(window.gaiaLayers.snapshot().edits).filter(it => it.link !== undefined && it.x !== 0);
                    return linked.length === 2;
                })()
                """.trimIndent()
            assertEquals("true", javascript(linkRoomLayers))
            val size = compose.runOnIdle { "native=" + web!!.width + "x" + web!!.height }
            val layout =
                javascript("['editor','stage','picture','status'].map(id=>document.getElementById(id).getBoundingClientRect().toJSON())")
            File(instrumentation.targetContext.filesDir, "qa-room-layout.txt").writeText(size + " " + layout)
            val target = File(instrumentation.targetContext.filesDir, if (afterlight) "qa-afterlight-editor.png" else "qa-room-editor.png")
            compose.waitUntil(30_000) {
                val capture = instrumentation.uiAutomation.takeScreenshot()
                val colors =
                    buildSet {
                        for (x in capture.width / 10 until capture.width * 9 / 10 step 32) {
                            for (y in capture.height / 8 until capture.height / 2 step 24) add(capture.getPixel(x, y))
                        }
                    }
                val visible = colors.size > 40
                if (visible) target.outputStream().use { capture.compress(Bitmap.CompressFormat.PNG, 100, it) }
                capture.recycle()
                visible
            }
        }
        javascript("document.getElementById('x').value='15';document.getElementById('x').dispatchEvent(new Event('change'));")
        if (!roomFixture) compose.waitUntil(5000) { dirty }
        compose.onNodeWithContentDescription("Undo").assertIsEnabled().performClick()
        if (!roomFixture) compose.waitUntil(5_000) { !dirty }
    }

    private fun generateMusicAfterTyping() {
        // On API 26 the IME can still be moving the dialog when Compose becomes idle.
        closeSoftKeyboard()
        InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(500, 5_000)
        compose
            .onNodeWithText("Generate music")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Music saved")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Music saved").assertExists()
    }

    private fun chooseAudioReference() {
        closeSoftKeyboard()
        compose
            .onNodeWithText("Audio")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        // A compact window can put the upload action below the fold.
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Upload instrumental")).fetchSemanticsNodes().isNotEmpty() }
        compose
            .onNodeWithText("Upload instrumental")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
    }

    private fun removeAndReselectTrack() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        // The system keyboard animates outside the Compose clock. Let it finish before locating the target.
        automation.waitForIdle(500, 5_000)
        val remove = compose.onNodeWithContentDescription("Remove selected track")
        remove.performScrollTo().assertIsDisplayed()
        musicScreen("remove")
        remove.performTouchInput { click() }
        remove.assertDoesNotExist()
        compose.onNodeWithText("Generate music").assertIsNotEnabled()
        compose.onNodeWithText("Sunrise").assertExists()
        compose.onNodeWithTag("choice-picker-Saved instrumental").performScrollTo().performClick()
        compose.onNodeWithText("Piano.wav").performClick()
    }

    private fun waitForTrackPosition(milliseconds: Float) {
        compose.waitUntil(15_000) {
            val track =
                compose
                    .onAllNodes(hasContentDescription("Track position"))
                    .fetchSemanticsNodes()
                    .firstOrNull()
            val position = track?.config?.get(SemanticsProperties.ProgressBarRangeInfo)?.current
            position != null && position >= milliseconds
        }
    }

    private fun musicScreen(name: String) {
        if (InstrumentationRegistry.getArguments().getString("musicFixture") == "true") {
            compose.waitForIdle()
            InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(500, 5000)
            captureStudioScreen("qa-$name.png")
        }
    }

    private fun captureStudioScreen(
        name: String,
        waitForThumbnail: Boolean = false,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitUntil(10_000) {
            val shot = instrumentation.uiAutomation.takeScreenshot()
            val colors =
                buildSet {
                    for (x in shot.width / 20 until shot.width / 2 step 6) {
                        for (y in shot.height / 3 until shot.height * 3 / 4 step 8) add(shot.getPixel(x, y))
                    }
                }
            val painted = !waitForThumbnail || colors.size > 900
            if (painted) {
                File(
                    instrumentation.targetContext.filesDir,
                    name,
                ).outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            shot.recycle()
            painted
        }
    }

    private fun openLibraryEditor(
        document: String,
        afterlight: Boolean,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val preview = File(instrumentation.targetContext.filesDir, "qa-afterlight.png")
        val source =
            item.copy(
                id = "room",
                type = "image",
                generationModel = "fixture/room",
                name = "Room.png",
                origin = "generated",
                mimeType = "image/png",
                width = 1536,
                height = 1024,
                createdAt = "2026-12-11T18:00:00Z",
                prompt = "A pendant light and its glow above a reading chair.",
            )
        val images =
            object : ImageMediaRepository {
                override suspend fun original(mediaId: String) = OriginalImage(preview.readBytes(), "image/png", source.name)

                override suspend fun export(mediaId: String) = error("No export expected")

                override suspend fun clearPrivateState() = Unit
            }
        val media =
            object : MediaRepository by library {
                override suspend fun mediaPage(
                    query: String?,
                    type: String?,
                    cursor: String?,
                    oldestFirst: Boolean,
                ) = MediaPage(listOf(source))
            }
        val creator =
            object : StudioFixture() {
                override suspend fun models(kind: String) =
                    if (kind == "image") {
                        listOf(GenerationModel("fixture/room", capabilities = GenerationCapabilities(supportsLayerEditor = true)))
                    } else {
                        listOf(GenerationModel("fixture/video"))
                    }

                override suspend fun layerDocument(request: LayerDocumentRequest) = document

                override suspend fun generate(
                    kind: String,
                    request: GenerationRequest,
                ) = error("No generation expected")

                override suspend fun notifyVideo(
                    mediaId: String?,
                    preview: String,
                ) = Unit

                override suspend fun describe(uri: String): LibraryUpload = error("No upload expected")

                override suspend fun upload(file: LibraryUpload): MediaItem = error("No upload expected")
            }
        val browse = compose.runOnIdle { MediaViewModel(media) }
        val studio = compose.runOnIdle { MediaCreationViewModel(creator, media) }
        compose.setContent {
            CompositionLocalProvider(LocalImageMediaRepository provides images.takeIf { afterlight }) {
                MaterialTheme { MediaScreen(browse, creation = studio) }
            }
        }
        if (afterlight) {
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasContentDescription(source.name)).fetchSemanticsNodes().isNotEmpty()
            }
            captureStudioScreen("qa-library.png", waitForThumbnail = true)
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Room.png"))
        compose.onNodeWithText("View details").performClick()
        compose.onNodeWithText("Image details").assertExists()
        if (afterlight) {
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasContentDescription(source.name)).fetchSemanticsNodes().size >= 2
            }
            compose.onAllNodes(hasContentDescription(source.name)).onLast().performClick()
            compose.onNodeWithContentDescription("Close image").performClick()
            compose.onNodeWithText("Copy prompt").performScrollTo().performClick()
            val clipboard = instrumentation.targetContext.getSystemService(ClipboardManager::class.java)
            assertEquals(
                source.prompt,
                clipboard.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
            compose.onNodeWithText("Copy filename").performScrollTo()
            captureStudioScreen("qa-image-detail.png")
        }
        compose.onNodeWithText("Edit layers").performScrollTo().performClick()
        compose.onNodeWithText("Prepare layers").performClick()
    }
}

@Composable
private fun MusicTestHost(content: @Composable () -> Unit) {
    GaiaTheme {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding()) { content() }
        }
    }
}

private abstract class StudioFixture : MediaCreationRepository {
    override suspend fun uploadAudio(
        source: ChatUploadSource,
        maxBytes: Long,
        partBytes: Int,
        progress: (ChatUploadProgress) -> Unit,
    ): MediaItem = error("No audio upload expected")
}

private class InstrumentalPicker(
    private val file: android.net.Uri,
) : ActivityResultRegistryOwner {
    override val activityResultRegistry =
        object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                check(contract is ActivityResultContracts.OpenDocument)
                check(input is Array<*> && "audio/wav" in input)
                dispatchResult(requestCode, file)
            }
        }
}

private class MusicFixture(
    private val item: MediaItem,
    private val includeOtherModels: Boolean = false,
    private val uploadResult: CompletableDeferred<MediaItem>? = null,
    private val beforeGenerate: suspend () -> Unit = {},
) : StudioFixture() {
    var last: GenerationRequest? = null
    private val capabilities =
        GenerationCapabilities(
            formats = listOf("mp3", "wav"),
            audioReference = true,
            editing = true,
            minReferenceSeconds = 3,
            maxReferenceSeconds = 307,
            maxReferenceBytes = 67_108_864,
            uploadPartBytes = 8_388_608,
        )

    override suspend fun models(kind: String): List<GenerationModel> =
        when {
            kind == "music" -> listOf(GenerationModel("fixture/music", "Lyria 4", "Google", capabilities))
            includeOtherModels -> listOf(GenerationModel("fixture/$kind"))
            else -> emptyList()
        }

    override suspend fun generate(
        kind: String,
        request: GenerationRequest,
    ): List<MediaItem> {
        assertEquals("music", kind)
        beforeGenerate()
        last = request
        return listOf(
            item.copy(
                id = "track",
                generationModel = request.model,
                prompt = request.prompt,
                music = true,
                editable = true,
                songTitle = "Amber Sky",
                songText = "Hello dawn",
            ),
        )
    }

    override suspend fun uploadAudio(
        source: ChatUploadSource,
        maxBytes: Long,
        partBytes: Int,
        progress: (ChatUploadProgress) -> Unit,
    ): MediaItem {
        assertEquals(12_000_000L, source.audioDurationUs)
        assertEquals(67_108_864L, maxBytes)
        assertEquals(8_388_608, partBytes)
        val size = checkNotNull(source.sizeBytes)
        progress(ChatUploadProgress(size / 2, size, false))
        return checkNotNull(uploadResult).await()
    }

    override suspend fun notifyVideo(
        mediaId: String?,
        preview: String,
    ) = error("Do not duplicate server notifications")

    override suspend fun describe(uri: String): LibraryUpload = error("No selection expected")

    override suspend fun upload(file: LibraryUpload): MediaItem = error("No upload expected")

    override suspend fun layerDocument(request: LayerDocumentRequest): String = error("No document expected")
}

private fun silentWave(): String {
    val samples = ByteArray(32_000 * 12)
    val wave =
        ByteBuffer
            .allocate(44 + samples.size)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray())
            .putInt(36 + samples.size)
            .put("WAVEfmt ".toByteArray())
            .putInt(16)
            .putShort(1)
            .putShort(1)
            .putInt(16_000)
            .putInt(32_000)
            .putShort(2)
            .putShort(16)
            .put("data".toByteArray())
            .putInt(samples.size)
            .put(samples)
    return "data:audio/wav;base64," + Base64.encodeToString(wave.array(), Base64.NO_WRAP)
}
