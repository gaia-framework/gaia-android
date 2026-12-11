package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.model.DurationRange
import com.gaiaframework.gaia.core.model.GenerationCapabilities
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.ReferenceLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class GenerationDraftTest {
    private val item = MediaItem("i", "Picture", "image", null, null, status = "ready")
    private val caps =
        GenerationCapabilities(
            firstLastFrames = true,
            maxReferences = 3,
            imageToVideo = true,
            referenceImages = true,
            videoEditing = true,
            videoExtension = true,
            extensionVideoOnly = true,
            durationControl = true,
            durationSeconds = mapOf("imageToVideo" to DurationRange(3, 7, 5, listOf(3, 5, 7))),
            referenceLimits = ReferenceLimits(1, 2, 1),
        )
    private val draft = GenerationDraft(GenerationModel("test", capabilities = caps), prompt = "Orbit the subject")

    @Test fun framesAllowSameImageAtBothEndsAndRequireStart() {
        val frames = draft.copy(mode = "frames").add(item).add(item)
        assertEquals(listOf("firstFrame", "lastFrame"), frames.request("video")?.references?.map { it.role })
        assertEquals("adaptive", frames.request("video")?.aspectRatio)
        assertEquals(5, frames.request("video")?.duration)
        assertFalse(frames.canAdd(item))
        assertNull(frames.copy(sources = frames.sources.drop(1)).request("video"))
    }

    @Test fun extensionAcceptsOnlyVideoAndExcludesUnsupportedOptions() {
        val extension = draft.copy(mode = "extend").add(item)
        assertNull(extension.request("video"))
        val request = extension.add(item.copy(type = "video")).request("video")!!
        assertEquals("extend", request.operation)
        assertEquals("adaptive", request.aspectRatio)
        assertNull(request.audio)
        assertNull(request.renderMode)
    }

    @Test fun genericReferenceCapAndDuplicateIdsAreEnforced() {
        val selection = draft.add(item)
        assertFalse(selection.canAdd(item.copy(id = "other")))
        assertFalse(selection.canAdd(item))
        assertEquals(1, selection.add(item).sources.size)
    }

    @Test fun upscaleUsesSourceIdAndAdvertisedScale() {
        val model =
            GenerationModel(
                "test",
                capabilities = GenerationCapabilities(sourceOperations = listOf("upscale"), upscaleSizes = listOf("2x")),
            )
        val upscale = GenerationDraft(model, mode = "upscale")
        assertNull(upscale.request("image"))
        val request = upscale.add(item).request("image")!!
        assertEquals("i", request.sourceMediaId)
        assertEquals("2x", request.size)
        assertEquals("Upscale image", request.prompt)
    }
}
