package com.gaiaframework.gaia

import android.graphics.Bitmap
import android.graphics.Color
import android.webkit.WebView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.features.NetworkImageMediaRepository
import com.gaiaframework.gaia.core.data.features.NetworkMediaCreationRepository
import com.gaiaframework.gaia.core.data.features.NetworkMediaRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.ImageResultProjection
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.MediaCreationApi
import com.gaiaframework.gaia.core.ui.LocalGeneratedImageTools
import com.gaiaframework.gaia.core.ui.LocalImageMediaRepository
import com.gaiaframework.gaia.core.ui.supportsLayerEditor
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationTimeline
import com.gaiaframework.gaia.feature.media.ChatLayerAction
import com.gaiaframework.gaia.feature.media.MediaCreationViewModel
import com.gaiaframework.gaia.feature.media.MediaScreen
import com.gaiaframework.gaia.feature.media.MediaViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Opt-in only. Use a disposable account and synthetic artwork with a short heading. */
class LayerizeLiveAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun editableLayersOpenFromALibraryImageOrACompletedToolInChat() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("mediaStudioBridge")
        val scenario = args.getString("layerScenario")
        assumeTrue("Requires an isolated media server", bridge != null && scenario in setOf("design", "original", "chat"))
        if (scenario != "chat") assumeTrue("Provider processing requires explicit opt-in", args.getString("prepareLayers") == "true")
        assertTrue(supportsLayerEditor())
        val session = runBlocking { NativeAcceptanceConnection.create(requireNotNull(bridge)) }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val mediaApi = session.retrofit.create(MediaApi::class.java)
        val images = NetworkImageMediaRepository(mediaApi, session.bare, context, true)
        try {
            val transport =
                session.client
                    .newBuilder()
                    .readTimeout(5, TimeUnit.MINUTES)
                    .build()
            val api =
                session.retrofit
                    .newBuilder()
                    .client(transport)
                    .build()
                    .create(MediaCreationApi::class.java)
            val library = NetworkMediaRepository(mediaApi, session.bare, context, true)
            val studio = compose.runOnIdle { MediaCreationViewModel(NetworkMediaCreationRepository(api, context), library) }
            val chat = if (scenario == "chat") loadChat(session, requireNotNull(args.getString("layerConversationId"))) else null
            val browser = compose.runOnIdle { MediaViewModel(library) }
            compose.setContent {
                CompositionLocalProvider(
                    LocalImageMediaRepository provides images,
                    LocalGeneratedImageTools provides { ChatLayerAction(it, studio) },
                ) {
                    GaiaTheme {
                        if (chat != null) {
                            ConversationTimeline(chat, 0, {}, {})
                        } else {
                            MediaScreen(browser, requireNotNull(args.getString("layerSourceId")), studio)
                        }
                    }
                }
            }
            if (chat == null) {
                prepareFromLibrary(scenario == "design")
            } else {
                compose.onNodeWithText("Layered image").assertExists()
                compose.onNodeWithText("Open layers").performScrollTo().performClick()
            }
            verifyCanvas(requireText = scenario == "design" || args.getString("requireLayerText") == "true")
            if (args.getString("exerciseLayerFiles") == "true") verifyFileActions()
        } finally {
            runBlocking { images.clearPrivateState() }
            session.close()
        }
    }

    private fun loadChat(
        session: NativeAcceptanceConnection,
        id: String,
    ): ChatsUiState {
        val api = session.retrofit
        val chats = NetworkConversationRepository(api.create(GaiaApi::class.java), api.create(AssistantApi::class.java))
        val history = runBlocking { chats.messages(id, includeIntermediate = true) }
        assertTrue(history.flatMap { it.content }.flatMap(ImageResultProjection::images).any { it.layerDocumentId != null })
        return ChatsUiState(selectedConversationId = id, showToolInvocations = false, messages = history)
    }

    private fun prepareFromLibrary(design: Boolean) {
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("Edit layers")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Edit layers").performScrollTo().performClick()
        if (design) {
            compose.onNodeWithText("Ideogram 4.6").assertExists()
            compose.onNodeWithText("Editable text").assertExists()
            compose
                .onNodeWithText("Objects to separate (optional)")
                .performScrollTo()
                .performTextInput("Separate the boat and sun. Keep the title editable.")
            closeSoftKeyboard()
        } else {
            compose.onNodeWithText("Prepare an editable document with the original image model.").assertExists()
            compose.onNodeWithText("Editable text").assertDoesNotExist()
        }
        compose.onNodeWithText("Prepare layers").performClick()
    }

    private fun verifyCanvas(requireText: Boolean) {
        compose.waitUntil(300_000) {
            val failure =
                hasText("Could not prepare", substring = true) or
                    hasText("could not be opened", substring = true) or
                    hasText("layer service is busy", substring = true)
            check(compose.onAllNodes(failure).fetchSemanticsNodes().isEmpty()) { "Layer request failed" }
            compose.onAllNodes(hasContentDescription("Close layer editor")).fetchSemanticsNodes().isNotEmpty()
        }
        var web: WebView? = null
        onView(isAssignableFrom(WebView::class.java)).check { view, error ->
            if (error != null) throw error
            web = view as WebView
        }

        fun javascript(source: String): String? {
            var result: String? = null
            val finished = CountDownLatch(1)
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                checkNotNull(web).evaluateJavascript(source) {
                    result = it
                    finished.countDown()
                }
            }
            check(finished.await(10, TimeUnit.SECONDS))
            return result
        }
        compose.waitUntil(30_000) {
            javascript("document.getElementById('picture')?.naturalWidth > 0 && document.getElementById('layer').options.length > 1") ==
                "true"
        }
        if (InstrumentationRegistry.getArguments().getString("captureHarborPoster") == "true") {
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Save draft")).fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(10_000) { javascript("!document.getElementById('selection').hidden") == "true" }
            captureHarborPoster("qa-layer-canvas.png")
        }
        val exercise =
            """
            (() => {
                const field = id => document.getElementById(id);
                function change(id, value) {
                    field(id).value = value;
                    field(id).dispatchEvent(new Event('change'));
                }
                const layers = field('layer');
                for (const option of layers.options) {
                    change('layer', option.value);
                    if ($requireText && field('textField').hidden) continue;
                    if (field('x').disabled) continue;
                    if ($requireText) {
                        change('textValue', 'QA');
                        change('hex', '#315491');
                    }
                    change('x', '12');
                    const edit = window.gaiaLayers.snapshot().edits[option.value];
                    if (edit?.x !== 12 || ($requireText && (edit.text !== 'QA' || edit.color !== '#315491'))) return false;
                    window.gaiaLayers.undo();
                    return field('x').valueAsNumber === 0;
                }
                return false;
            })()
            """.trimIndent()
        assertEquals("true", javascript(exercise))
        if (requireText && InstrumentationRegistry.getArguments().getString("captureHarborPoster") == "true") {
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Unsaved changes")).fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(10_000) {
                javascript(
                    "document.getElementById('selection').offsetWidth > 0 && " +
                        "document.getElementById('selection').offsetWidth < document.getElementById('picture').width / 4",
                ) == "true"
            }
            captureHarborPoster("qa-layer-edited.png")
        }
    }

    // Opt-in only on a disposable emulator whose document picker uses local Downloads.
    private fun verifyFileActions() {
        compose.onNodeWithContentDescription("View original").performClick()
        compose.onNodeWithText("Original image").assertExists()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Save draft").performClick()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        checkNotNull(device.wait(Until.findObject(By.res("android:id/button1")), 10_000))
        device.pressBack()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Save draft")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Save draft").performClick()
        saveLocalCopy(device, "json")
        for ((label, extension) in listOf("PNG image" to "png", "SVG with layers" to "svg")) {
            compose.onNodeWithText("Export").performClick()
            compose.onNodeWithText(label).performClick()
            saveLocalCopy(device, extension)
        }
    }

    private fun saveLocalCopy(
        device: UiDevice,
        extension: String,
    ) {
        val name = "gaia-layers-${UUID.randomUUID()}.$extension"
        require(device.wait(Until.hasObject(By.text("Downloads")), 10_000))
        val field = checkNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10_000))
        field.text = name
        checkNotNull(device.wait(Until.findObject(By.res("android:id/button1")), 5_000)).click()
        val path = "/sdcard/Download/$name"
        val feedback = if (extension == "json") "Draft saved" else "Image exported"
        compose.waitUntil(20_000) {
            compose.onAllNodes(hasText(feedback)).fetchSemanticsNodes().isNotEmpty() &&
                (device.executeShellCommand("stat -c %s $path").trim().toLongOrNull() ?: 0) > 100
        }
        check(name.startsWith("gaia-layers-") && !name.contains('/'))
        device.executeShellCommand("rm $path")
    }

    // For the synthetic QA poster, wait for the red boat to paint, not just for SVG decoding.
    private fun captureHarborPoster(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        UiDevice.getInstance(instrumentation).waitForIdle(1_000)
        compose.waitUntil(10_000) {
            val shot = instrumentation.uiAutomation.takeScreenshot()
            val painted =
                (shot.width / 8 until shot.width * 3 / 4 step 6).any { x ->
                    (shot.height / 8 until shot.height * 3 / 4 step 6).any { y ->
                        val color = shot.getPixel(x, y)
                        Color.red(color) - Color.green(color) > 90
                    }
                }
            if (painted) {
                File(instrumentation.targetContext.filesDir, name)
                    .outputStream()
                    .use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            shot.recycle()
            painted
        }
    }
}
