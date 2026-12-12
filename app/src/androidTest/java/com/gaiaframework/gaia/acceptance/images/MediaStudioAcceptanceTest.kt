package com.gaiaframework.gaia

import android.content.ClipboardManager
import android.graphics.Bitmap
import android.view.View
import android.webkit.WebView
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.domain.features.ImageMediaRepository
import com.gaiaframework.gaia.core.domain.features.MediaCreationRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.domain.features.OriginalImage
import com.gaiaframework.gaia.core.model.GenerationCapabilities
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.GenerationRequest
import com.gaiaframework.gaia.core.model.LibraryUpload
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.ui.LayerCanvas
import com.gaiaframework.gaia.core.ui.LayerInput
import com.gaiaframework.gaia.core.ui.LocalImageMediaRepository
import com.gaiaframework.gaia.core.ui.supportsLayerEditor
import com.gaiaframework.gaia.feature.media.MediaCreationViewModel
import com.gaiaframework.gaia.feature.media.MediaScreen
import com.gaiaframework.gaia.feature.media.MediaViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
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

    @Test fun videoDialogSubmitsTheCatalogModelAndCreatesANotification() {
        var submitted: GenerationRequest? = null
        var notified: String? = null
        val fixture =
            object : MediaCreationRepository {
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

                override suspend fun layerDocument(sourceMediaId: String): String = error("No document expected")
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

    @Test fun layerHostOpensTheSceneAndSendsDirtyStateThroughItsRestrictedBridge() {
        var dirty = false
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 60">
                <rect id="object" width="20" height="30" fill="#aaaaaa"/>
                <circle id="glow" cx="5" cy="5" r="2" fill="#ffffff"/></svg>"""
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
            check(finished.await(3, TimeUnit.SECONDS))
            return result
        }
        compose.waitUntil(20000) { (javascript("document.getElementById('layer')?.options.length")?.toIntOrNull() ?: 0) >= 2 }
        if (roomFixture) {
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
                javascript("['editor','stage','picture','actions'].map(id=>document.getElementById(id).getBoundingClientRect().toJSON())")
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
        assertEquals("false", javascript("document.getElementById('undo').disabled"))
    }

    private fun captureRoomScreen(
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
            object : MediaCreationRepository {
                override suspend fun models(kind: String) =
                    if (kind == "image") {
                        listOf(GenerationModel("fixture/room", capabilities = GenerationCapabilities(supportsLayerEditor = true)))
                    } else {
                        listOf(GenerationModel("fixture/video"))
                    }

                override suspend fun layerDocument(sourceMediaId: String) = document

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
            captureRoomScreen("qa-library.png", waitForThumbnail = true)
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
            captureRoomScreen("qa-image-detail.png")
        }
        compose.onNodeWithText("Edit layers").performScrollTo().performClick()
        compose.onNodeWithText("Prepare layers").performClick()
    }
}
