package com.gaiaframework.gaia

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.gaiaframework.gaia.core.data.features.NetworkImageMediaRepository
import com.gaiaframework.gaia.core.domain.features.OriginalImage
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.dto.MediaDto
import com.gaiaframework.gaia.core.network.dto.MediaListDto
import com.gaiaframework.gaia.core.ui.LocalImageMediaRepository
import com.gaiaframework.gaia.core.ui.SavedImageCard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Real Android decoding, network, Compose and FileProvider; no retained account or providers. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
class NativeImageMediaAcceptanceTest {
    @get:Rule
    val compose = createComposeRule(effectContext = StandardTestDispatcher())

    private val server = MockWebServer()
    private val calls = AtomicInteger()
    private lateinit var directory: File
    private lateinit var context: Context
    private lateinit var repository: NetworkImageMediaRepository
    private lateinit var mediaClient: OkHttpClient
    private lateinit var api: MediaApi
    private var mime = "image/png"

    @Before
    fun prepare() {
        val certificate =
            HeldCertificate
                .Builder()
                .commonName("fixture.test")
                .addSubjectAlternativeName("fixture.test")
                .build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        server.useHttps(serverTls.sslSocketFactory(), false)
        server.start()
        val real = InstrumentationRegistry.getInstrumentation().targetContext
        // FileProvider caches its path strategy by authority. Initialize it with the real
        // application roots, not a per-test ContextWrapper whose cache directory changes.
        androidx.core.content.FileProvider.getUriForFile(
            real,
            "${real.packageName}.files",
            File(real.cacheDir, "media_exports/fixture-root.png"),
        )
        directory = File(real.cacheDir, "media_exports/acceptance-${UUID.randomUUID()}")
        check(directory.mkdirs())
        context =
            object : ContextWrapper(real) {
                override fun getCacheDir(): File = directory
            }
        api =
            object : MediaApi {
                override suspend fun removeFromLibrary(id: String): MediaDto = error("Removal is forbidden")

                override suspend fun mediaPage(
                    query: String?,
                    type: String?,
                    cursor: String?,
                    limit: Int,
                    sort: String,
                ): MediaListDto = error("Listing is not part of this fixture")

                override suspend fun deleteMedia(id: String): Unit = error("Deletion is forbidden")

                override suspend fun media(id: String): MediaDto {
                    calls.incrementAndGet()
                    return MediaDto(
                        id,
                        "image",
                        mime,
                        "original.wrong",
                        server
                            .url("/image")
                            .newBuilder()
                            .host("fixture.test")
                            .build()
                            .toString(),
                        "",
                        fileSize = 0,
                        origin = "fixture",
                        status = "ready",
                        createdAt = "",
                        updatedAt = "",
                    )
                }
            }
        mediaClient =
            OkHttpClient
                .Builder()
                .dns { listOf(InetAddress.getByName("127.0.0.1")) }
                .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
                .build()
        repository = NetworkImageMediaRepository(api, mediaClient, context)
    }

    @After
    fun cleanup() =
        runBlocking {
            repository.clearPrivateState()
            server.shutdown()
            // Only the UUID directory this test created, never the retained app cache or account.
            check(directory.name.startsWith("acceptance-"))
            directory.deleteRecursively()
            Unit
        }

    @Test
    fun startupSweepsStaleOwnedExportsButPreservesRecentAndUnrelatedFiles() =
        runBlocking {
            // Settle this fixture's first startup before simulating process recreation.
            repository.clearPrivateState()
            val root = File(directory, "media_exports/native-images").apply { mkdirs() }
            val stale = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
            File(stale, "old.png").writeBytes(fixture("png"))
            check(stale.setLastModified(System.currentTimeMillis() - 700_000))
            val recent = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
            val recentFile = File(recent, "new.png").apply { writeBytes(fixture("png")) }
            val unrelated = File(root, "not-an-export").apply { mkdirs() }
            val unrelatedFile = File(unrelated, "keep.txt").apply { writeText("fixture") }
            val recreated = NetworkImageMediaRepository(api, OkHttpClient(), context)
            withTimeout(5_000) { while (stale.exists()) delay(20) }
            assertTrue(recentFile.exists())
            assertTrue(unrelatedFile.exists())
            assertEquals(0, calls.get())
            recreated.clearPrivateState()
        }

    @Test
    fun cancelledLogoutCallerStillRemovesOnlyOwnedExports() =
        runBlocking {
            repository.clearPrivateState()
            val root = File(directory, "media_exports/native-images").apply { mkdirs() }
            val owned = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
            File(owned, "image.png").writeBytes(fixture("png"))
            val unrelated = File(root, "keep.txt").apply { writeText("fixture") }
            launch {
                currentCoroutineContext().cancel()
                repository.clearPrivateState()
            }.join()
            assertFalse(owned.exists())
            assertTrue(unrelated.exists())
        }

    @Test
    fun platformDecodesOriginalFormatsAndRetainsAlpha() =
        runBlocking {
            for (format in listOf("png", "jpeg", "webp")) {
                mime = "image/$format"
                val bytes = fixture(format)
                server.enqueue(image(bytes))
                val original = repository.original("fixture-$format")
                assertArrayEquals(bytes, original.bytes)
                assertEquals(mime, original.mimeType)
                assertEquals(if (format == "jpeg") "original.jpg" else "original.$format", original.fileName)
                val bitmap = checkNotNull(BitmapFactory.decodeByteArray(original.bytes, 0, original.bytes.size))
                assertEquals(2, bitmap.width)
                assertEquals(2, bitmap.height)
                if (format != "jpeg") {
                    assertTrue(bitmap.hasAlpha())
                    assertEquals(0, Color.alpha(bitmap.getPixel(1, 0)))
                    assertEquals(128, Color.alpha(bitmap.getPixel(0, 1)))
                }
                bitmap.recycle()
                val request = checkNotNull(server.takeRequest(5, TimeUnit.SECONDS))
                assertNull(request.getHeader("Authorization"))
                assertNull(request.getHeader("Cookie"))
            }
        }

    @Test
    fun exportsPreserveBytesAndOnlyOwnedTemporaryFilesAreCleaned() =
        runBlocking {
            val unrelated = File(directory, "keep.txt").apply { writeText("unrelated fixture") }
            for (format in listOf("png", "jpeg", "webp")) {
                mime = "image/$format"
                val bytes = fixture(format)
                server.enqueue(image(bytes))
                val export = repository.export("fixture-$format")
                val uri = Uri.parse(export.contentUri)
                assertEquals("content", uri.scheme)
                assertEquals("${context.packageName}.files", uri.authority)
                assertEquals(mime, export.mimeType)
                context.contentResolver.openInputStream(uri).use { assertArrayEquals(bytes, checkNotNull(it).readBytes()) }
            }
            assertTrue(File(directory, "media_exports/native-images").walkTopDown().any { it.isFile })
            repository.clearPrivateState()
            assertFalse(File(directory, "media_exports/native-images").walkTopDown().any { it.isFile })
            assertTrue(unrelated.exists())
        }

    @Test
    fun galleryStartsAtSelectionAndPagesInCollectionOrder() {
        val png = fixture("png")
        val images = listOf("third", "first", "second").map { SavedImageReference(it) }
        val originals =
            object : com.gaiaframework.gaia.core.domain.features.ImageMediaRepository {
                override suspend fun original(mediaId: String) = OriginalImage(png, "image/png", "$mediaId.png")

                override suspend fun export(mediaId: String) = error("Unexpected export")

                override suspend fun clearPrivateState() = Unit
            }
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalImageMediaRepository provides originals) {
                    SavedImageCard(images[1], gallery = images)
                }
            }
        }
        awaitDisplayedImage("first.png").performClick()
        compose.onNodeWithText("2 of 3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous photo").performClick()
        compose.onNodeWithText("1 of 3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous photo").assertIsNotEnabled()
        awaitDisplayedImage("third.png").performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 of 3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next photo").performClick()
        compose.onNodeWithText("3 of 3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next photo").assertIsNotEnabled()
        awaitDisplayedImage("second.png")
        compose.onNodeWithContentDescription("Fit image").performClick()
        compose.onNodeWithContentDescription("Close image").performClick()
        compose.onNodeWithContentDescription("first.png").assertIsDisplayed()
    }

    private fun awaitDisplayedImage(name: String): SemanticsNodeInteraction {
        // The page counter can change before the original finishes decoding.
        val image = compose.onNodeWithContentDescription(name)
        compose.waitUntil(5_000) { image.isDisplayed() }
        return image
    }

    @Test
    fun documentPickerUsesLoadedOriginalMimeAfterPreviewDecoding() {
        val reference = mutableStateOf(SavedImageReference("save-png"))
        val captured = mutableListOf<android.content.Intent>()
        val registry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    captured.add(contract.createIntent(context, input))
                    dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                }
            }
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry = registry
            }
        server.enqueue(image(fixture("png")))
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalImageMediaRepository provides repository, LocalActivityResultRegistryOwner provides owner) {
                    SavedImageCard(reference.value)
                }
            }
        }
        listOf("png" to "image/png", "jpeg" to "image/jpeg", "webp" to "image/webp").forEachIndexed { index, (format, expectedMime) ->
            if (index > 0) {
                mime = expectedMime
                server.enqueue(image(fixture(format)))
                compose.runOnIdle { reference.value = SavedImageReference("save-$format") }
            }
            compose.waitUntil(10_000) {
                compose
                    .onAllNodes(
                        androidx.compose.ui.test
                            .hasText(expectedMime),
                    ).fetchSemanticsNodes()
                    .isNotEmpty() &&
                    compose
                        .onAllNodes(
                            androidx.compose.ui.test
                                .hasContentDescription("Save image") and
                                androidx.compose.ui.test
                                    .isEnabled(),
                        ).fetchSemanticsNodes()
                        .isNotEmpty()
            }
            compose.onNodeWithContentDescription("Save image").performClick()
            compose.runOnIdle {
                assertEquals(index + 1, captured.size)
                assertEquals(android.content.Intent.ACTION_CREATE_DOCUMENT, captured.last().action)
                assertEquals(expectedMime, captured.last().type)
                assertTrue(captured.last().categories.contains(android.content.Intent.CATEGORY_OPENABLE))
                val extension = if (format == "jpeg") "jpg" else format
                assertEquals("original.$extension", captured.last().getStringExtra(android.content.Intent.EXTRA_TITLE))
            }
        }
    }

    @Test
    fun systemDocumentPickerSavesOriginalWebp() {
        mime = "image/webp"
        val bytes = fixture("webp")
        server.enqueue(image(bytes))
        server.enqueue(image(bytes))
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalImageMediaRepository provides repository) {
                    SavedImageCard(SavedImageReference("save-fixture"))
                }
            }
        }
        compose.waitUntil(10_000) {
            compose
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasContentDescription("original.webp"),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.onNodeWithContentDescription("Save image").performClick()
        saveFixtureToDownloads(compose, bytes, "webp")
    }

    @Test
    fun systemShareDeliversOriginalBytesToSeparateTestApp() {
        val started = android.os.SystemClock.elapsedRealtime()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        mime = "image/webp"
        val bytes = fixture("webp")
        server.enqueue(image(bytes))
        // Previews retain only downsampled bitmaps. Explicit export reads original bytes again.
        server.enqueue(image(bytes))
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalImageMediaRepository provides repository) {
                    SavedImageCard(SavedImageReference("share-fixture"))
                }
            }
        }
        compose.waitUntil(10_000) {
            compose
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasContentDescription("original.webp"),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.onNodeWithContentDescription("Share image").performClick()
        val receiverPackage = InstrumentationRegistry.getInstrumentation().context.packageName
        var target = findImageShareReceiver(device, receiverPackage)
        while (!target.isClickable && target.parent != null) target = target.parent
        target.clickAndWait(Until.newWindow(), 5_000)
        device.waitForIdle()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        // The separate-UID receiver is outside Compose's accessibility owner. Verify its
        // new receipt rather than relying on a cached cross-app accessibility window.
        val deadline = android.os.SystemClock.elapsedRealtime() + 15_000
        var received = false
        while (!received && android.os.SystemClock.elapsedRealtime() < deadline) {
            val receipt =
                device
                    .executeShellCommand(
                        "run-as $receiverPackage cat files/image-share-receipt.txt",
                    ).trim()
                    .split('|')
            received = receipt.size == 3 && (receipt[0].toLongOrNull() ?: 0) >= started && receipt[1] == "image/webp" && receipt[2] == hash
            if (!received) android.os.SystemClock.sleep(100)
        }
        assertTrue("The separate app must receive the original WebP through its temporary URI grant", received)
        device.pressBack()
    }

    private fun findImageShareReceiver(
        device: UiDevice,
        receiverPackage: String,
    ): UiObject2 {
        val sheet = By.res("android:id/contentPanel").scrollable(true).hasDescendant(By.res("android:id/resolver_list"))
        var expanded = false
        var destination: UiObject2? = null

        try {
            // Keep pumping Compose until the asynchronous export opens the system chooser.
            compose.waitUntil(15_000) {
                destination = device.findObject(By.text("GAIA image test receiver")) ?: device.findObject(By.text(receiverPackage))
                if (destination == null && !expanded) {
                    // On large screens and Android 17 the collapsed sheet can show only suggested apps.
                    device.findObject(sheet)?.let {
                        it.swipe(Direction.UP, 0.65f)
                        expanded = true
                    }
                }
                destination != null
            }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError("Share target unavailable (foreground package: ${device.currentPackageName})", timeout)
        }

        return checkNotNull(destination) { "System chooser did not expose the isolated receiver" }
    }

    @Test
    fun sharedReadsSurviveOneCancellationAndRecoveryIsBounded() =
        runBlocking {
            server.enqueue(image(fixture("png")).setBodyDelay(300, TimeUnit.MILLISECONDS))
            val first = async { repository.original("shared") }
            val second = async { repository.original("shared") }
            delay(100)
            first.cancel()
            assertEquals("image/png", second.await().mimeType)
            assertEquals(1, calls.get())
            repeat(2) { server.enqueue(MockResponse().setResponseCode(403)) }
            assertTrue(runCatching { repository.original("expired") }.isFailure)
            assertEquals(3, calls.get())
            assertEquals(3, server.requestCount)
        }

    @Test
    fun invalidBytesMimeAndRedirectsFailWithoutRegeneration() =
        runBlocking {
            val responses =
                listOf(
                    MockResponse().setBody("<html>not an image</html>"),
                    image(fixture("webp")),
                    MockResponse().setResponseCode(302).setHeader("Location", server.url("/unexpected")),
                )
            responses.forEachIndexed { index, response ->
                server.enqueue(response)
                assertTrue(runCatching { repository.original("bad-$index") }.isFailure)
            }
            assertEquals(3, server.requestCount)
        }

    @Test
    fun previewSurvivesMetadataRotationAndOpensNativeViewer() {
        server.enqueue(image(fixture("png")))
        val reference = mutableStateOf(SavedImageReference("stable", url = "https://old.test/image"))
        var selections = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalImageMediaRepository provides repository) {
                    SavedImageCard(reference.value, onUseForEdit = { selections++ })
                }
            }
        }
        compose.waitUntil(10_000) {
            compose
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasContentDescription("original.png"),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.onNodeWithText("Use for edit").assertIsDisplayed().performClick()
        assertEquals(1, selections)
        compose.runOnIdle { reference.value = reference.value.copy(url = "https://new.test/image", urlExpiresAt = "later") }
        compose.waitForIdle()
        assertEquals(1, calls.get())
        compose.onNodeWithContentDescription("original.png").performClick()
        compose.onNodeWithContentDescription("Fit image").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Close image").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Close image").assertDoesNotExist()
        compose.onNodeWithText("Use for edit").assertIsDisplayed()
        assertEquals(1, calls.get())
    }

    @Test
    fun loadingActionsAndViewerRemainAccessibleAcrossThemesAndLargeText() {
        server.enqueue(image(fixture("png")).setBodyDelay(2, TimeUnit.SECONDS))
        val dark = mutableStateOf(false)
        val large = mutableStateOf(false)
        compose.setContent {
            val density = LocalDensity.current
            MaterialTheme(colorScheme = if (dark.value) darkColorScheme() else lightColorScheme()) {
                CompositionLocalProvider(
                    LocalImageMediaRepository provides repository,
                    LocalDensity provides Density(density.density, if (large.value) 2f else 1f),
                ) {
                    Box(Modifier.width(320.dp)) {
                        SavedImageCard(SavedImageReference("theme-fixture"), onUseForEdit = {})
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Loading image").assertIsDisplayed()
        compose.waitUntil(10_000) {
            compose
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasContentDescription("original.png"),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        for (mode in listOf(false, true)) {
            compose.runOnIdle {
                dark.value = mode
                large.value = true
            }
            compose.onNodeWithText("Use for edit").assertIsDisplayed()
            compose.onNodeWithContentDescription("Save image").assertIsDisplayed()
            compose.onNodeWithContentDescription("Share image").assertIsDisplayed()
            compose.onNodeWithContentDescription("original.png").performClick()
            compose.onNodeWithContentDescription("Fit image").assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription("Close image").assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription("Close image").assertDoesNotExist()
        }
        assertEquals(1, calls.get())
    }

    @Test
    fun timedOutSavedImageShowsAnErrorAndLoadsAfterReopening() {
        val delayedApi =
            object : MediaApi by api {
                var delayNext = true

                override suspend fun media(id: String): MediaDto {
                    if (delayNext) {
                        delayNext = false
                        kotlinx.coroutines.awaitCancellation()
                    }
                    return api.media(id)
                }
            }
        val slow = NetworkImageMediaRepository(delayedApi, mediaClient, context, allowLoopbackHttp = false, readDeadlineMs = 2_000)
        val display = mutableStateOf(true)
        try {
            compose.setContent {
                MaterialTheme {
                    CompositionLocalProvider(LocalImageMediaRepository provides slow) {
                        if (display.value) SavedImageCard(SavedImageReference("timed-out"))
                    }
                }
            }
            val error = "Image unavailable. It may have been removed or access may have changed."
            compose.waitUntil(10_000) {
                compose
                    .onAllNodes(
                        androidx.compose.ui.test
                            .hasText(error),
                    ).fetchSemanticsNodes()
                    .isNotEmpty()
            }
            compose.onNodeWithText(error).assertIsDisplayed()
            compose.runOnIdle { display.value = false }
            compose.waitForIdle()
            server.enqueue(image(fixture("png")))
            compose.runOnIdle { display.value = true }
            compose.waitUntil(10_000) {
                compose
                    .onAllNodes(
                        androidx.compose.ui.test
                            .hasContentDescription("original.png"),
                    ).fetchSemanticsNodes()
                    .isNotEmpty()
            }
            compose.onNodeWithContentDescription("original.png").assertIsDisplayed()
        } finally {
            runBlocking { slow.clearPrivateState() }
        }
    }

    @Test
    fun paintsErasesUndoesAndAppliesAnOpaqueMaskAtSourceSize() {
        val source = android.graphics.Bitmap.createBitmap(160, 80, android.graphics.Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.GRAY)
        val png =
            java.io.ByteArrayOutputStream().use { bytes ->
                source.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bytes)
                bytes.toByteArray()
            }
        server.enqueue(image(png))
        var received: ByteArray? = null
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalImageMediaRepository provides repository) {
                    com.gaiaframework.gaia.core.ui.ImagePaintEditor(SavedImageReference("source"), 16_822_272, {}) { bytes, _ ->
                        received =
                            bytes
                    }
                }
            }
        }
        val canvas = compose.onNodeWithContentDescription("Image selection canvas")
        compose.waitUntil(10_000) {
            compose
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasContentDescription("Image selection canvas"),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.onNodeWithText("Apply selection").assertIsNotEnabled()
        val minimumTouchSize = context.resources.displayMetrics.density * 48 - 1
        for (label in listOf("Brush", "Erase", "Move", "Cancel", "Apply selection")) {
            val target = compose.onNodeWithText(label).fetchSemanticsNode().touchBoundsInRoot
            assertTrue("$label must be at least 48 dp tall", target.height >= minimumTouchSize)
            assertTrue("$label must be at least 48 dp wide", target.width >= minimumTouchSize)
        }

        // Pinching in either drawing mode cancels the tentative first pointer stroke.
        fun pinch() =
            canvas.performTouchInput {
                down(
                    0,
                    center -
                        androidx.compose.ui.geometry
                            .Offset(16f, 0f),
                )
                down(
                    1,
                    center +
                        androidx.compose.ui.geometry
                            .Offset(16f, 0f),
                )
                moveTo(
                    0,
                    center -
                        androidx.compose.ui.geometry
                            .Offset(26f, 0f),
                )
                moveTo(
                    1,
                    center +
                        androidx.compose.ui.geometry
                            .Offset(26f, 0f),
                )
                up(1)
                up(0)
            }
        pinch()
        compose.onNodeWithText("Apply selection").assertIsNotEnabled()
        compose.onNodeWithText("Undo").assertIsNotEnabled()
        compose.onNodeWithText("Erase").performClick()
        pinch()
        compose.onNodeWithText("Undo").assertIsNotEnabled()
        compose.onNodeWithText("Brush").performClick()
        canvas.performTouchInput {
            down(center)
            up()
        }
        compose.onNodeWithText("Erase").performClick()
        compose
            .onNodeWithContentDescription(
                "Brush size",
            ).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) {
                it(0.14f)
            }
        canvas.performTouchInput {
            down(center)
            up()
        }
        compose.onNodeWithText("Apply selection").performClick()
        compose.waitUntil {
            compose
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasText("Paint an area before applying the selection."),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithText("Move").performClick()
        compose.onNodeWithText("Drag to pan. Pinch to zoom.").assertIsDisplayed()
        compose.onNodeWithText("Brush").performClick()
        compose.onNodeWithText("Apply selection").performClick()
        compose.waitUntil(10_000) { received != null }
        val mask = checkNotNull(received).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        assertEquals(160, mask.width)
        assertEquals(80, mask.height)
        assertEquals(Color.WHITE, mask.getPixel(80, 40))
        assertEquals(Color.BLACK, mask.getPixel(1, 1))
    }

    private fun fixture(format: String): ByteArray {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val images = JSONObject(assets.open("image-fixtures.json").bufferedReader().use { it.readText() }).getJSONArray("images")
        val fixture = (0 until images.length()).map(images::getJSONObject).single { it.getString("format") == format }
        return Base64.decode(fixture.getString("base64"), Base64.DEFAULT)
    }

    private fun image(bytes: ByteArray): MockResponse = MockResponse().setBody(Buffer().write(bytes))
}
