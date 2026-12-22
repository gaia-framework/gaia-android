package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.domain.features.MediaCreationRepository
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.GenerationCapabilities
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.LayerDocumentRequest
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LayerEditorStateTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val image = MediaItem("a", "card.png", "image", null, null, status = "ready", mimeType = "image/png")
    private val original = GenerationModel("google/banana", capabilities = GenerationCapabilities(supportsLayerEditor = true))
    private val design = GenerationModel("fixture/design", capabilities = GenerationCapabilities(layerization = "design"))
    private val text = GenerationModel("fixture/text", capabilities = GenerationCapabilities(layerization = "text"))
    private val models = listOf(text, original, design, original.copy(id = "fixture/legacy"))
    private val state = CreationState(catalogs = mapOf("image" to models))

    @Test fun choicesPreserveOriginalEditorsAndPreferDesignOnUploads() {
        for (mime in listOf("image/png", "image/jpeg", "image/webp")) {
            assertEquals(listOf(design, text), state.layerModels(null, mime))
            assertEquals(listOf(design, text), state.layerModels("fixture/legacy", mime))
        }
        assertEquals(listOf(original, design, text), state.layerModels(original.id, image.mimeType))
        assertTrue(state.layerModels(null, "image/gif").isEmpty())
        assertTrue(CreationState().layerModels(null, image.mimeType).isEmpty())
        val legacy = models.last()
        val oldServer = CreationState(catalogs = mapOf("image" to listOf(legacy)))
        assertEquals(listOf(legacy), oldServer.layerModels(legacy.id, image.mimeType))
        assertTrue(oldServer.layerModels(null, image.mimeType).isEmpty())
    }

    @Test fun designOptionsNeverLeakToTextSourcesOrOriginalModels() {
        val form = LayerEditorState(image.copy(generationModel = original.id), models, model = design)
        assertEquals(LayerDocumentRequest("a", design.id, editableText = true), form.request())
        val guided = form.copy(prompt = "  sailboat  ", editableText = false)
        assertEquals(LayerDocumentRequest("a", design.id, "sailboat", false), guided.request())
        assertEquals(LayerDocumentRequest("a", text.id), guided.copy(model = text).request())
        assertEquals(LayerDocumentRequest("a"), guided.copy(model = original).request())
        assertNull(guided.copy(prompt = "x".repeat(1001)).request())
        assertNull(guided.copy(source = image.copy(status = "pending")).request())
        assertNull(guided.copy(source = image.copy(type = "video")).request())
        assertNull(guided.copy(model = GenerationModel("other")).request())
    }

    @Test fun reopeningSavedDocumentsNeverGeneratesAndDoesNotReplaceTheLibraryDraft() =
        runTest {
            val creator = mockk<MediaCreationRepository>()
            coEvery { creator.models(any()) } returns emptyList()
            coEvery { creator.models("image") } returns models
            coEvery { creator.layerDocument(any()) } answers { firstArg<LayerDocumentRequest>().layerDocumentId ?: "automatic" }
            val vm = MediaCreationViewModel(creator, mockk())
            advanceUntilIdle()
            assertTrue(vm.openEditor(image))
            coVerify(exactly = 0) { creator.layerDocument(any()) }
            vm.prepareLayers()
            vm.prepareLayers()
            advanceUntilIdle()
            assertEquals(
                "automatic",
                vm.state.value.editor
                    ?.draft
                    ?.svg,
            )
            vm.closeEditor()
            for (id in listOf("first", "second", "first")) {
                assertTrue(vm.openEditor(image, id))
                advanceUntilIdle()
                assertEquals(
                    id,
                    vm.state.value.editor
                        ?.draft
                        ?.svg,
                )
                vm.closeEditor()
            }
            assertTrue(vm.openEditor(image))
            assertTrue(checkNotNull(vm.state.value.editor).canResume)
            vm.prepareLayers()
            advanceUntilIdle()
            assertEquals(
                "automatic",
                vm.state.value.editor
                    ?.draft
                    ?.svg,
            )
            coVerify(exactly = 1) { creator.layerDocument(LayerDocumentRequest("a", design.id, editableText = true)) }
            coVerify(exactly = 3) { creator.layerDocument(any()) }
        }

    @Test fun filesDraftDoesNotReplaceTheSelectedExtractionEvenWhenSavedAgain() =
        runTest {
            val creator = mockk<MediaCreationRepository>()
            coEvery { creator.models(any()) } returns emptyList()
            coEvery { creator.models("image") } returns models
            coEvery { creator.layerDocument(any()) } returns "prepared"
            val vm = MediaCreationViewModel(creator, mockk())
            advanceUntilIdle()
            assertTrue(vm.openEditor(image))
            vm.prepareLayers()
            advanceUntilIdle()
            vm.closeEditor()

            assertTrue(vm.openEditor(image))
            vm.rememberDraft("external", "{}", imported = true)
            assertEquals(LayerDraft("external"), checkNotNull(vm.state.value.editor).draft)
            vm.rememberDraft("external", "edited")
            assertEquals(LayerDraft("external", "edited"), checkNotNull(vm.state.value.editor).draft)
            vm.closeEditor()

            assertTrue(vm.openEditor(image))
            vm.prepareLayers()
            assertEquals(LayerDraft("prepared"), checkNotNull(vm.state.value.editor).draft)
            coVerify(exactly = 1) { creator.layerDocument(any()) }
        }

    @Test fun failedReceiptCannotFallBackToPaidExtractionEvenWithoutACatalog() =
        runTest {
            val creator = mockk<MediaCreationRepository>()
            coEvery { creator.models(any()) } returns emptyList()
            coEvery { creator.layerDocument(any()) } throws IllegalStateException()
            val vm = MediaCreationViewModel(creator, mockk())
            advanceUntilIdle()
            assertFalse(vm.openEditor(image))
            assertTrue(vm.openEditor(image, "missing"))
            advanceUntilIdle()
            assertEquals(LayerFailure.UNAVAILABLE, checkNotNull(vm.state.value.editor).failure)
            coEvery { creator.layerDocument(any()) } throws GaiaServiceException(429, null, "Too many requests")
            vm.prepareLayers()
            advanceUntilIdle()
            assertEquals(LayerFailure.BUSY, checkNotNull(vm.state.value.editor).failure)
            coVerify(exactly = 2) { creator.layerDocument(LayerDocumentRequest("a", layerDocumentId = "missing")) }
            coVerify(exactly = 2) { creator.layerDocument(any()) }
        }
}
