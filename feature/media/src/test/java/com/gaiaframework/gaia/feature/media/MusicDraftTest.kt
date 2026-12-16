package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.GenerationCapabilities
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.GenerationRequest
import com.gaiaframework.gaia.core.model.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicDraftTest {
    private val caps =
        GenerationCapabilities(
            formats = listOf("mp3", "wav", "invalid"),
            audioReference = true,
            editing = true,
            minReferenceSeconds = 3,
            maxReferenceSeconds = 307,
            maxReferenceBytes = 1000,
            uploadPartBytes = 100,
        )
    private val model = GenerationModel("fixture/music", capabilities = caps)
    private val draft = GenerationDraft(model, prompt = "  Jazz trio  ")
    private val reference =
        MediaItem(
            "source",
            "Jazz.wav",
            "audio",
            null,
            null,
            status = "ready",
            mimeType = "audio/wav",
            durationSeconds = 3.0,
            fileSize = 1000,
        )
    private val song = reference.copy(music = true, editable = true, generationModel = model.id)
    private val expected = GenerationRequest(model.id, "Jazz trio", format = "mp3")

    @Test fun sourceRolesAreExclusiveAndFormatBelongsToSelectedModel() {
        assertEquals(expected, draft.request("music"))
        assertNull(draft.copy(mode = "reference").request("music"))
        assertNull(draft.copy(mode = "edit").request("music"))
        assertNull(draft.withTrack(song).request("music"))
        assertNull(draft.copy(format = "invalid").request("music"))
        assertNull(draft.copy(prompt = " ").request("music"))
        assertNull(draft.copy(prompt = "a".repeat(8001)).request("music"))
        val selected = draft.copy(mode = "reference", format = "wav").withTrack(reference)
        assertEquals(expected.copy(format = "wav", referenceMediaId = reference.id), selected.request("music"))
        assertNull(selected.copy(sources = selected.sources + selected.sources).request("music"))
        assertEquals(expected.copy(editMediaId = song.id), draft.copy(mode = "edit").withTrack(song).request("music"))
    }

    @Test fun trackTitleStaysSeparateFromPromptAndFileName() {
        val titled = song.copy(songTitle = "Night train", prompt = "Electric jazz")
        assertEquals("Night train", titled.libraryTitle())
        assertEquals("Electric jazz", titled.copy(songTitle = "").libraryTitle())
        assertEquals("Jazz.wav", titled.copy(music = false).libraryTitle())
    }

    @Test fun editsRequireAnEditableSongAndItsOwnModel() {
        val state = CreationState(catalogs = mapOf("music" to listOf(model)))
        assertEquals(model, state.editModel(song))
        assertNull(state.editModel(reference))
        assertNull(state.editModel(song.copy(status = "deleted")))
        assertNull(state.editModel(song.copy(music = false)))
        assertNull(state.editModel(song.copy(editable = false)))
        assertNull(state.editModel(song.copy(generationModel = "other/model")))
        assertFalse(model.copy(capabilities = caps.copy(editing = false)).acceptsTrack("edit", song))
    }

    @Test fun uploadAndSavedReferencesUseCatalogBoundsWithoutOpeningAnyFiles() {
        fun source(length: Long) = ChatUploadSource("Jazz.wav", 1000, "audio/wav", length) { error("No read expected") }
        assertTrue(caps.acceptsUpload(source(3_000_000)))
        assertFalse(caps.acceptsUpload(source(2_999_999)))
        assertTrue(caps.acceptsUpload(source(307_000_000)))
        assertFalse(caps.acceptsUpload(source(307_000_001)))
        assertFalse(caps.copy(uploadPartBytes = null).acceptsUpload(source(5_000_000)))
        assertFalse(caps.copy(audioReference = false).acceptsUpload(source(5_000_000)))
        assertTrue(model.acceptsTrack("reference", reference.copy(mimeType = "audio/mpeg")))
        assertFalse(model.acceptsTrack("reference", reference.copy(fileSize = 1001)))
        assertFalse(model.acceptsTrack("reference", reference.copy(mimeType = "audio/ogg")))
        assertFalse(model.acceptsTrack("reference", reference.copy(type = "video")))
        assertFalse(model.acceptsTrack("reference", reference.copy(durationSeconds = 1.0)))
        assertFalse(model.acceptsTrack("reference", reference.copy(status = "pending")))
    }
}
