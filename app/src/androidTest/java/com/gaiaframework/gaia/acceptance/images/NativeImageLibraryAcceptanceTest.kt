package com.gaiaframework.gaia

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ContextWrapper
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.ui.LocalImageEditDraft
import com.gaiaframework.gaia.core.ui.LocalImageMediaRepository
import com.gaiaframework.gaia.feature.chats.ChatsAction
import com.gaiaframework.gaia.feature.chats.ChatsViewModel
import com.gaiaframework.gaia.feature.media.MediaScreen
import com.gaiaframework.gaia.feature.media.MediaViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Read-only native library-to-unsent-draft journey; never starts a Run or changes a retained profile. */
@RunWith(AndroidJUnit4::class)
class NativeImageLibraryAcceptanceTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun filteredLibraryLoadsAnOlderPageAndSeparatesRemovalFromDeletion() {
        val first = MediaItem("first", "Meeting notes", "document", null, null, status = "completed")
        val older = first.copy(id = "older", name = "Meeting minutes")
        val removed = mutableListOf<String>()
        val cursors = mutableListOf<String?>()
        var deleteAttempts = 0
        val repository =
            object : MediaRepository {
                override suspend fun mediaPage(
                    query: String?,
                    type: String?,
                    cursor: String?,
                    oldestFirst: Boolean,
                ): MediaPage {
                    if (query != "Meeting" || type != "document" || !oldestFirst) return MediaPage(emptyList())
                    cursors.add(cursor)
                    if (cursors == listOf(null, "older-page")) error("Fixture page temporarily unavailable")
                    return if (cursor == null) MediaPage(listOf(first), "older-page") else MediaPage(listOf(older))
                }

                override suspend fun media(id: String) = if (id == first.id) first else older

                override suspend fun removeFromLibrary(id: String) {
                    removed.add(id)
                }

                override suspend fun delete(id: String) {
                    assertEquals("older", id)
                    deleteAttempts++
                    if (deleteAttempts == 1) error("Transient storage failure")
                    throw GaiaServiceException(409, "media_in_use", "Referenced by fixture")
                }

                override suspend fun export(id: String) = error("No export requested")

                override suspend fun clearPrivateState() = Unit
            }
        val model = compose.runOnIdle { MediaViewModel(repository) }
        compose.setContent { MaterialTheme { MediaScreen(model) } }
        val library = compose.onNode(hasScrollToIndexAction())
        if (compose.onAllNodesWithContentDescription("Filters and sort").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithContentDescription("Filters and sort").performClick()
        }
        library.performScrollToNode(hasText("Oldest first"))
        compose.onNodeWithText("Oldest first").performClick()
        library.performScrollToNode(hasText("All media"))
        compose.onNodeWithText("All media").performClick()
        compose.onNodeWithText("Documents").performClick()
        compose.onNode(hasSetTextAction() and hasText("Search Library")).performTextInput("Meeting")
        compose.waitUntil(5_000) { model.state.value.nextCursor == "older-page" }
        library.performScrollToNode(hasText("Load more"))
        compose.onNodeWithText("Load more").performClick()
        library.performScrollToNode(hasText("Try again"))
        compose.onNodeWithText("Try again").performClick()
        library.performScrollToNode(hasText("Meeting minutes"))
        assertEquals(listOf(null, "older-page", "older-page"), cursors)
        compose.onNodeWithText("Meeting minutes").performClick()
        compose.onNodeWithText("Delete permanently").performScrollTo().performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Couldn’t delete this item.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Try again").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, deleteAttempts)
        compose.onNodeWithText("Try again").performScrollTo().performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("A conversation or run uses this item.", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.onNodeWithText("Remove from Library").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("older"), removed) }
        library.performScrollToNode(hasText("Meeting notes"))
        compose.onNodeWithText("Meeting notes").assertIsDisplayed()
        compose.onNodeWithText("Meeting minutes").assertDoesNotExist()
        library.performScrollToNode(hasText("Search Library"))
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.waitUntil(5_000) {
            model.state.value.query
                .isEmpty() &&
                !model.state.value.loading
        }
        assertEquals("document", model.state.value.type)
        library.performScrollToNode(hasText("Clear filters"))
        compose.onNodeWithText("Clear filters").performClick()
        compose.waitUntil(5_000) { model.state.value.type == null && !model.state.value.loading }
        assertTrue(model.state.value.oldestFirst)
        compose.onNodeWithText("Clear filters").assertDoesNotExist()
    }

    @Test
    fun librarySelectionCreatesIsolatedNativeDraftAcrossThemes() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("nativeImageBridge")
        val mediaId = args.getString("nativeImageExpectedMedia")
        assumeTrue("Explicit read-only disposable fixture required", bridge != null && mediaId != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val originalAccessibilityFlags = instrumentation.uiAutomation.serviceInfo.flags
        val real = instrumentation.targetContext
        val root = File(real.cacheDir, "media_exports/acceptance-${UUID.randomUUID()}")
        check(root.mkdirs())
        val context =
            object : ContextWrapper(real) {
                override fun getCacheDir(): File = root
            }
        val fixture = runBlocking { NativeImageLiveFixture.create(context, checkNotNull(bridge), "openai/gpt-6-astra") }
        val item = MediaItem(checkNotNull(mediaId), "Shared acceptance image", "image", null, null, status = "completed")
        val store = ViewModelStore()
        lateinit var media: MediaViewModel
        lateinit var draft: ChatsViewModel
        val selection = mutableStateOf<SavedImageReference?>(null)
        val dark = mutableStateOf(false)
        try {
            instrumentation.uiAutomation.serviceInfo =
                instrumentation.uiAutomation.serviceInfo.apply {
                    flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                }
            runBlocking { fixture.dependencies.drafts.write(ChatDraft(null, "Keep my other draft")) }
            instrumentation.runOnMainSync {
                media =
                    MediaViewModel(
                        object : MediaRepository {
                            override suspend fun mediaPage(
                                query: String?,
                                type: String?,
                                cursor: String?,
                                oldestFirst: Boolean,
                            ) = MediaPage(listOf(item))

                            override suspend fun removeFromLibrary(id: String): Unit = error("Removal is forbidden")

                            override suspend fun media(id: String) = item.also { check(id == it.id) }

                            override suspend fun delete(id: String): Unit = error("Deletion is forbidden")

                            override suspend fun export(id: String) = error("Image actions use original-file delivery")

                            override suspend fun clearPrivateState() = Unit
                        },
                    )
                draft = fixture.viewModel()
                store.put("library", media)
                store.put("draft", draft)
            }
            compose.setContent {
                MaterialTheme(colorScheme = if (dark.value) darkColorScheme() else lightColorScheme()) {
                    CompositionLocalProvider(
                        LocalImageMediaRepository provides fixture.images,
                        LocalImageEditDraft provides { selection.value = it },
                    ) {
                        MediaScreen(viewModel = media)
                        selection.value?.let { NativeImageDraftContent(it, draft) { selection.value = null } }
                    }
                }
            }
            compose.waitUntil(30_000) { !media.state.value.loading && !draft.state.value.isLoading }
            listOf(false, true).forEach { isDark ->
                compose.runOnIdle { dark.value = isDark }
                compose.onNodeWithText(item.name).assertIsEnabled().performClick()
                try {
                    compose.waitUntil(30_000) {
                        compose.onAllNodesWithText("Use for edit").fetchSemanticsNodes().any {
                            !it.config.contains(SemanticsProperties.Disabled)
                        }
                    }
                } catch (error: Exception) {
                    throw AssertionError(compose.onRoot().printToString(), error)
                }
                compose.onNodeWithText("Use for edit").assertIsDisplayed().performClick()
                compose.waitUntil(30_000) { draft.state.value.savedImages.size == 1 }
                // Auto-focus must resize the draft, not pan its close action off screen.
                compose.waitUntil(30_000) {
                    instrumentation.uiAutomation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                }
                compose.waitUntil(30_000) { compose.onNodeWithText("Close new chat").isDisplayed() }
                compose.onNodeWithText("Close new chat").assertIsDisplayed()
                compose.onNodeWithText("Remove image 1").assertIsDisplayed()
                compose.onNodeWithText("Tool settings").assertIsDisplayed()
                compose.runOnIdle {
                    assertTrue(draft.state.value.isolatedDraft)
                    assertNull(draft.state.value.activeRunId)
                    assertEquals("openai/gpt-6-astra", draft.state.value.selectedModel)
                    assertEquals(
                        mediaId,
                        draft.state.value.savedImages
                            .single()
                            .mediaId,
                    )
                    draft.onAction(ChatsAction.UseImageForEdit(SavedImageReference(mediaId)))
                    assertEquals(1, draft.state.value.savedImages.size)
                }
                compose.onNodeWithText("Close new chat").performClick()
                compose.waitUntil(30_000) { compose.onAllNodesWithText("Close new chat").fetchSemanticsNodes().isEmpty() }
                assertEquals("Keep my other draft", runBlocking { fixture.dependencies.drafts.read() }.text)
            }
        } finally {
            instrumentation.uiAutomation.serviceInfo =
                instrumentation.uiAutomation.serviceInfo.apply {
                    flags = originalAccessibilityFlags
                }
            instrumentation.runOnMainSync { store.clear() }
            fixture.close()
            check(root.canonicalPath.startsWith(real.cacheDir.canonicalPath + File.separator))
            root.deleteRecursively()
        }
    }
}
