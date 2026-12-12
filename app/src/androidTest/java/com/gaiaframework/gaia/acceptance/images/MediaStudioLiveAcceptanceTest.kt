package com.gaiaframework.gaia

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.VideoView
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.FileProvider
import androidx.media3.ui.PlayerView
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkMediaCreationRepository
import com.gaiaframework.gaia.core.data.features.NetworkMediaRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.GenerationRequest
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.VideoReference
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.MediaCreationApi
import com.gaiaframework.gaia.core.ui.LocalOpenSavedMedia
import com.gaiaframework.gaia.core.ui.LocalVideoMediaRepository
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationTimeline
import com.gaiaframework.gaia.feature.media.MediaCreationViewModel
import com.gaiaframework.gaia.feature.media.MediaScreen
import com.gaiaframework.gaia.feature.media.MediaViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

class MediaStudioLiveAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun disposableCatalogAndOptionalReferenceRender() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("mediaStudioBridge")
        assumeTrue("A disposable native acceptance connection is required", bridge != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val session = runBlocking { NativeAcceptanceConnection.create(requireNotNull(bridge)) }
        try {
            val client =
                session.client
                    .newBuilder()
                    .readTimeout(30, TimeUnit.MINUTES)
                    .build()
            val retrofit =
                session.retrofit
                    .newBuilder()
                    .client(client)
                    .build()
            val production = NetworkMediaCreationRepository(retrofit.create(MediaCreationApi::class.java), context)
            val media = NetworkMediaRepository(retrofit.create(MediaApi::class.java), session.bare, context, true)
            val vm = compose.runOnIdle { MediaViewModel(media) }
            val studio = compose.runOnIdle { MediaCreationViewModel(production, media) }
            compose.setContent { MaterialTheme { MediaScreen(vm, creation = studio) } }
            compose.waitUntil(
                30_000,
            ) {
                compose
                    .onAllNodes(
                        hasText("Create video"),
                    ).fetchSemanticsNodes()
                    .isNotEmpty()
            }
            compose.onNodeWithText("Create video").performClick()
            compose.onNodeWithText("Prompt").performScrollTo().assertExists()
            if (args.getString("uploadReference") != "true") return
            val source = runBlocking { uploadReference(context, production) }
            val requested = args.getString("renderModel") ?: return
            runBlocking {
                val model = production.models("video").single { it.id == requested }
                assertTrue(model.capabilities.referenceImages || model.capabilities.imageToVideo)
                val saved =
                    production
                        .generate(
                            "video",
                            GenerationRequest(
                                model.id,
                                "A gentle camera drift across the reference image.",
                                resolution = model.capabilities.resolutions.firstOrNull(),
                                duration =
                                    model.capabilities.durationSeconds["imageToVideo"]
                                        ?.min
                                        .takeIf { model.capabilities.durationControl },
                                audio = false.takeIf { model.capabilities.outputAudio },
                                references =
                                    listOf(
                                        VideoReference(source, if (model.capabilities.referenceImages) "reference" else "firstFrame"),
                                    ),
                            ),
                        ).first()
                assertTrue(media.media(saved.id).type == "video")
                production.notifyVideo(saved.id, "Android reference render")
            }
        } finally {
            session.close()
        }
    }

    @Test fun savedVideoPlaysFromItsLibraryDetail() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("mediaStudioBridge")
        val id = args.getString("savedVideoId")
        assumeTrue("A disposable render is required", bridge != null && id != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val session = runBlocking { NativeAcceptanceConnection.create(requireNotNull(bridge)) }
        try {
            val backend = NetworkMediaRepository(session.retrofit.create(MediaApi::class.java), session.bare, context, true)
            val localDelivery = loopbackDelivery(backend, session.configuration.apiBaseUrl, args.getString("signedHost"))
            val model = compose.runOnIdle { MediaViewModel(localDelivery) }
            compose.setContent { MaterialTheme { MediaScreen(model, initialMediaId = requireNotNull(id)) } }
            compose.waitUntil(30_000) {
                model.state.value.selected
                    ?.id == id &&
                    !model.state.value.previewLoading
            }
            var player: VideoView? = null
            onView(
                isAssignableFrom(VideoView::class.java),
            ).check { view, error ->
                if (error != null) throw error
                player = view as VideoView
            }
            compose.waitUntil(20_000) { compose.runOnIdle { (player?.duration ?: 0) > 0 } }
            compose.onNodeWithContentDescription("Play video").performClick()
            compose.waitUntil(15_000) { compose.runOnIdle { (player?.currentPosition ?: 0) > 250 } }
            compose.onNodeWithContentDescription("Pause video").performClick()
            compose.onNodeWithText("Copy filename").performScrollTo().assertExists()
            val capture = instrumentation.uiAutomation.takeScreenshot()
            val file = File(context.filesDir, "qa-video-detail.png")
            file.outputStream().use { capture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            capture.recycle()
        } finally {
            session.close()
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test
    fun savedGeneratedVideoPlaysInlineAndFullscreenFromTheChatTimeline() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("mediaStudioBridge")
        val id = args.getString("savedVideoId")
        assumeTrue("A disposable saved clip is required", bridge != null && id != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val session = runBlocking { NativeAcceptanceConnection.create(requireNotNull(bridge)) }
        try {
            val backend = NetworkMediaRepository(session.retrofit.create(MediaApi::class.java), session.bare, context, true)
            val repository = loopbackDelivery(backend, session.configuration.apiBaseUrl, args.getString("signedHost"))
            val media = JsonObject(mapOf("type" to JsonPrimitive("video"), "mediaId" to JsonPrimitive(requireNotNull(id))))
            val tool =
                RunContent(
                    "tool_invocation",
                    functionName = "generate_video",
                    status = "completed",
                    displayResult = JsonObject(mapOf("videos" to JsonArray(listOf(media)))),
                )
            val question = RunContent("text", text = "Make a short video using the golden circle reference.")
            val state =
                ChatsUiState(
                    selectedConversationId = "fixture",
                    showToolInvocations = false,
                    messages =
                        listOf(
                            ConversationMessage("q", 1, "user", null, listOf(question), null, "fixture"),
                            ConversationMessage("a", 2, "assistant", "GAIA", listOf(tool), null, "fixture"),
                        ),
                )
            var opened: String? = null
            compose.setContent {
                CompositionLocalProvider(LocalVideoMediaRepository provides repository, LocalOpenSavedMedia provides { opened = it }) {
                    MaterialTheme { ConversationTimeline(state, 0, {}, {}) }
                }
            }

            fun playingPlayer(): PlayerView {
                var view: PlayerView? = null
                compose.waitUntil(25_000) {
                    // A device decoder failure can replace the player with its software fallback.
                    onView(isAssignableFrom(PlayerView::class.java)).check { found, _ -> view = found as? PlayerView }
                    compose.runOnIdle { (view?.player?.currentPosition ?: 0) > 200 }
                }
                return requireNotNull(view)
            }
            compose.onNodeWithText("Generated video").assertExists()
            compose.onNodeWithText("Play inline").performClick()
            val inline = playingPlayer()
            compose.runOnIdle {
                inline.player?.pause()
                inline.hideController()
            }
            val shot = instrumentation.uiAutomation.takeScreenshot()
            File(context.filesDir, "qa-chat-video.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            shot.recycle()
            compose.onNodeWithText("Play video").performClick()
            playingPlayer()
            compose.onNodeWithContentDescription("Close video").performClick()
            compose.onNodeWithText("Video details").performClick()
            assertTrue(opened == id)
        } finally {
            session.close()
        }
    }

    private fun loopbackDelivery(
        backend: MediaRepository,
        base: String,
        signedHost: String?,
    ): MediaRepository {
        val servedOrigin = URI(base)
        // The disposable server signs its external URL. Serve those identical bytes over the selected ADB reverse tunnel.
        return object : MediaRepository by backend {
            override suspend fun media(id: String): MediaItem {
                val media = backend.media(id)
                val source = URI(requireNotNull(media.previewUrl))
                require(source.scheme == "https" && source.host == signedHost)
                val local = "http://127.0.0.1:" + servedOrigin.port + source.rawPath + "?" + source.rawQuery
                return media.copy(previewUrl = local)
            }
        }
    }

    private suspend fun uploadReference(
        context: Context,
        repository: NetworkMediaCreationRepository,
    ): String {
        val dir = File(context.cacheDir, "chat_capture").apply { mkdirs() }
        val file = File.createTempFile("reference", ".png", dir)
        try {
            val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(34, 74, 110))
            val paint = Paint().apply { color = Color.rgb(237, 183, 82) }
            canvas.drawCircle(316f, 230f, 105f, paint)
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            val uri =
                FileProvider
                    .getUriForFile(context, context.packageName + ".files", file)
            val selected = repository.describe(uri.toString())
            val saved = repository.upload(selected.copy(name = "Android golden circle reference"))
            assertTrue(saved.type == "image" && saved.name == "Android golden circle reference.png")
            return saved.id
        } finally {
            file.delete()
        }
    }
}
