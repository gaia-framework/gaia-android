package com.gaiaframework.gaia

import android.content.ContextWrapper
import android.os.Bundle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.gaiaframework.gaia.core.model.ImageResultProjection
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.ui.LocalImageMediaRepository
import com.gaiaframework.gaia.feature.chats.ChatsAction
import com.gaiaframework.gaia.feature.chats.ChatsScreen
import com.gaiaframework.gaia.feature.chats.ChatsViewModel
import com.gaiaframework.gaia.feature.chats.LocalComputerPicker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Paid tests are opt-in, only against the budget-hooked disposable backend. NEVER run on a retained account. */
@RunWith(AndroidJUnit4::class)
class NativeImageLiveAcceptanceTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var viewModel: ChatsViewModel
    private lateinit var fixture: NativeImageLiveFixture

    @Test
    fun nativeChatGenerationAndSavedReferenceEditing() {
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("nativeImageBridge")
        assumeTrue("Explicit disposable backend and budget reservation required", bridge != null)
        val nativeModel = arguments.getString("nativeImageModel")
        val resumeConversation = arguments.getString("nativeImageResumeConversation")
        val recoveryRun = arguments.getString("nativeImageRecoveryRun")
        val readOnly = arguments.getString("nativeImageReadOnly") == "true"
        val model = nativeModel ?: arguments.getString("nativeImageChatModel") ?: "openai/gpt-5.6-terra"
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val real = instrumentation.targetContext
        val root = File(real.cacheDir, "media_exports/acceptance-${UUID.randomUUID()}")
        check(root.mkdirs())
        val context =
            object : ContextWrapper(real) {
                override fun getCacheDir(): File = root
            }
        val permissionOnly = arguments.getString("nativeImagePermissions") == "true"
        val selectedFunctions =
            if (arguments.getString("nativeImageGlobalsOff") ==
                "true"
            ) {
                emptyList()
            } else {
                listOf("generate_image", "edit_image")
            }
        fixture = runBlocking { NativeImageLiveFixture.create(context, checkNotNull(bridge), model, selectedFunctions) }
        val store = ViewModelStore()
        try {
            instrumentation.runOnMainSync {
                viewModel = fixture.viewModel()
                store.put("image-acceptance", viewModel)
            }
            compose.setContent {
                MaterialTheme {
                    CompositionLocalProvider(
                        LocalImageMediaRepository provides fixture.images,
                        LocalComputerPicker provides remember { fixture.computerPickerViewModel() },
                    ) {
                        ChatsScreen(
                            initialRoute =
                                resumeConversation?.let {
                                    "chat/$it" + (
                                        recoveryRun?.let { run ->
                                            "?runId=$run"
                                        } ?: ""
                                    )
                                } ?: "chat/new",
                            viewModel = viewModel,
                        )
                    }
                }
            }
            compose.waitUntil(30_000) {
                !viewModel.state.value.isLoading &&
                    viewModel.state.value.imageCatalog.chatModels
                        .any { it.id == model }
            }
            assertFalse("Image discovery must succeed before paid acceptance", viewModel.state.value.imageCatalog.discoveryFailed)
            if (permissionOnly) {
                checkNotNull(resumeConversation) { "Permission checks require a prepared disposable assistant conversation" }
                compose.waitUntil(20_000) { !viewModel.state.value.isLoadingMessages }
                val prior =
                    viewModel.state.value.messages
                        .count { it.role == "assistant" }
                if (!readOnly) {
                    compose
                        .onNodeWithText(
                            "Message GAIA",
                        ).performTextInput("Permission acceptance. Reply READY only. Do not call any tool or generate images.")
                    compose.onNodeWithContentDescription("Send message").performClick()
                }
                compose.waitUntil(60_000) {
                    !viewModel.state.value.isSending &&
                        !viewModel.state.value.isLoadingMessages &&
                        (
                            readOnly ||
                                viewModel.state.value.messages
                                    .count { it.role == "assistant" } > prior
                        ) &&
                        viewModel.state.value.messages
                            .lastOrNull { it.role == "assistant" }
                            ?.content
                            ?.any { it.text?.trim() == "READY" } ==
                        true
                }
                assertEquals(null, viewModel.state.value.errorMessage)
                assertEquals(null, viewModel.state.value.pendingApproval)
                assertTrue(imageReferences().isEmpty())
                // Check the rendered native answer rather than only the recovered message model.
                assertNotNull(UiDevice.getInstance(instrumentation).wait(Until.findObject(By.textContains("READY")), 10_000))
                instrumentation.sendStatus(0, Bundle().apply { putString("nativeImagePermissionConversation", resumeConversation) })
                return
            }
            if (readOnly) {
                compose.waitUntil(30_000) { imageReferences().any { it.mediaId == arguments.getString("nativeImageExpectedMedia") } }
                assertEquals(arguments.getString("nativeImageExpectedMedia"), latestImage().mediaId)
                if (recoveryRun != null) assertNotNull("Failed continuation must remain visible", viewModel.state.value.errorMessage)
                record("read-only-recovery", latestImage())
                useLatestForEdit(latestImage())
                return
            }
            val seed = arguments.getString("nativeImageSeed")
            if (seed != null) {
                compose.runOnIdle { seed.split(',').forEach { viewModel.onAction(ChatsAction.UseImageForEdit(SavedImageReference(it))) } }
                val editor = checkNotNull(arguments.getString("nativeImageEditor"))
                val scenario = arguments.getString("nativeImageScenario")
                val requestedChange =
                    when (scenario) {
                        "sequential" ->
                            "Add a thin green circle around the blue triangle. Preserve everything else. " +
                                "Use low quality, size 1024x1024 and PNG output."
                        "multiple" ->
                            "Combine the two references into one image: orange triangle on the left, blue triangle on the right. " +
                                "Use low quality, size 1024x1024 and JPEG output with compression 80."
                        else -> "Change only the triangle to green."
                    }
                step(
                    "Use edit_image exactly once with $editor on the attached saved image${if (seed.contains(
                            ',',
                        )
                    ) {
                        "s"
                    } else {
                        ""
                    }}. $requestedChange Create exactly one image. Do not generate a replacement or use another tool.",
                )
                latestImage().also { record("edited", it) }
            } else {
                val firstPrompt =
                    if (nativeModel == null) {
                        "Use generate_image exactly once with openai/gpt-image-2.5-flare. Create one flat orange triangle centered on a white background. quality low, size 1024x1024, outputFormat png. No other tools."
                    } else {
                        "Generate exactly one image of a flat orange triangle centered on a white background."
                    }
                if (resumeConversation == null) {
                    step(firstPrompt)
                } else {
                    compose.waitUntil(20_000) { !viewModel.state.value.isLoadingMessages && imageReferences().isNotEmpty() }
                }
                val first = latestImage()
                record("generated", first)
                useLatestForEdit(first)
                val secondPrompt =
                    if (nativeModel == null) {
                        "Use edit_image exactly once with openai/gpt-image-2.5-sunburst on the attached saved image. Change only the triangle to blue. Preserve its shape and background. One image, quality low, size 1024x1024, outputFormat webp, outputCompression 80. No other tools."
                    } else {
                        "Edit the attached image directly: change only the triangle to blue. Preserve its shape and white background. Return exactly one image."
                    }
                step(secondPrompt)
                val second = latestImage()
                assertNotEquals(first.mediaId, second.mediaId)
                record("edited", second)
                if (nativeModel == null) {
                    useLatestForEdit(second)
                    step(
                        "Use edit_image exactly once with openai/gpt-image-2.5-sunburst. Add a thin green circle around the blue triangle in the attached latest image. Preserve everything else. Exactly one low-quality 1024x1024 PNG image. No other tools.",
                    )
                    record("sequential-edit", latestImage())
                } else {
                    assertTrue(
                        viewModel.state.value.messages
                            .flatMap { it.content }
                            .none { it.functionName == "edit_image" },
                    )
                }
            }
            val conversationId = checkNotNull(viewModel.state.value.selectedConversationId)
            val before = latestImage().mediaId
            compose.runOnIdle {
                viewModel.onAction(ChatsAction.BackToList)
                viewModel.onAction(ChatsAction.SelectConversation(conversationId))
            }
            compose.waitUntil(20_000) {
                !viewModel.state.value.isLoadingMessages &&
                    viewModel.state.value.messages
                        .isNotEmpty()
            }
            assertEquals(before, latestImage().mediaId)
            assertNotNull(viewModel.state.value.selectedConversationId)
        } finally {
            instrumentation.runOnMainSync { store.clear() }
            runBlocking { fixture.images.clearPrivateState() }
            fixture.close()
            check(root.name.startsWith("acceptance-"))
            root.deleteRecursively()
        }
    }

    private fun step(prompt: String) {
        compose.onNodeWithText("Message GAIA").performTextInput(prompt)
        compose.onNodeWithContentDescription("Send message").performClick()
        val approved = mutableSetOf<String>()
        while (true) {
            compose.waitUntil(240_000) { viewModel.state.value.pendingApproval != null || !viewModel.state.value.isSending }
            val pending = viewModel.state.value.pendingApproval ?: break
            check(approved.add(pending.approvalRequestId)) { "Approval must never be replayed" }
            compose
                .onNodeWithText("Approve")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            compose.waitUntil(20_000) {
                viewModel.state.value.pendingApproval
                    ?.approvalRequestId != pending.approvalRequestId
            }
        }
        assertEquals("Run must finish without silently substituting a model", null, viewModel.state.value.errorMessage)
        // The terminal SSE event precedes the saved-message GET. The UI retains streamed
        // content during this handoff; assertions about history must await hydration.
        compose.waitUntil(20_000) {
            viewModel.state.value.errorMessage != null ||
                (
                    !viewModel.state.value.isLoadingMessages &&
                        viewModel.state.value.streamedContent
                            .isEmpty() &&
                        imageReferences().isNotEmpty()
                )
        }
        assertEquals("Run must remain successful after history hydration", null, viewModel.state.value.errorMessage)
    }

    private fun imageReferences(): List<SavedImageReference> =
        (
            viewModel.state.value.messages
                .filter { it.role == "assistant" }
                .flatMap { it.content } + viewModel.state.value.streamedContent
        ).flatMap { ImageResultProjection.images(it) + listOfNotNull(ImageResultProjection.reference(it)) }
            .distinctBy { it.mediaId }

    private fun latestImage(): SavedImageReference =
        imageReferences().lastOrNull() ?: error("Completed native conversation did not contain a saved image")

    private fun useLatestForEdit(image: SavedImageReference) {
        val actions = compose.onAllNodesWithText("Use for edit")
        actions[actions.fetchSemanticsNodes().lastIndex].performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(
                listOf(image.mediaId),
                viewModel.state.value.savedImages
                    .map { it.mediaId },
            )
            val model = viewModel.state.value.selectedModel
            viewModel.onAction(ChatsAction.UseImageForEdit(image))
            assertEquals(1, viewModel.state.value.savedImages.size)
            assertEquals(model, viewModel.state.value.selectedModel)
        }
    }

    private fun record(
        stage: String,
        image: SavedImageReference,
    ) {
        InstrumentationRegistry.getInstrumentation().sendStatus(
            0,
            Bundle().apply {
                putString("nativeImageStage", stage)
                putString("nativeImageMediaId", image.mediaId)
                putString("nativeImageConversationId", viewModel.state.value.selectedConversationId)
                putString("nativeImageMime", image.mimeType)
            },
        )
    }
}
