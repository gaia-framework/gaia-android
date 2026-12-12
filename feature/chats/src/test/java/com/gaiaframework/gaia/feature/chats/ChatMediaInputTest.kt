package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ChatInputLimits
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.SavedImageReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ChatMediaInputTest {
    private val photo = ChatsAction.AddImage("photo.jpg", "image/jpeg", byteArrayOf(1))
    private val audio = ChatsAction.AddImage("voice.m4a", "audio/mp4", byteArrayOf(2))
    private val saved = ChatsAction.UseImageForEdit(SavedImageReference("saved"))
    private val initial = ChatsUiState(imageCatalog = ImageCatalog(maximumReferences = 7))

    private fun ChatsUiState.applyAction(action: ChatsAction) = ChatActionReducer.reduce(this, action, ChatDraft(null, "")).state

    private fun modelState(limits: ChatInputLimits): ChatsUiState {
        val model =
            CatalogModel("model", "Model", "llm", inputModalities = listOf("image", "video", "audio"), inputLimits = limits)
        return initial.copy(selectedModel = model.id, imageCatalog = initial.imageCatalog.copy(chatModels = listOf(model)))
    }

    @Test fun mixedPicksCountSavedImagesAndRejectOversizeBatchesWithoutTruncation() {
        val state = modelState(ChatInputLimits(maxAttachments = 10, maxImages = 7, maxVideos = 1, maxAudioFiles = 2))
        val video = ChatsAction.AddImage("test.mp4", "video/mp4", byteArrayOf(4))
        val photos = state.applyAction(ChatsAction.AddFiles(List(6) { photo })).applyAction(saved)
        assertEquals(0, photos.remainingAttachments("image"))
        assertEquals(6, photos.applyAction(photo).attachments.size)
        assertEquals(1, photos.applyAction(ChatsAction.UseImageForEdit(SavedImageReference("more"))).savedImages.size)
        assertEquals(2, photos.remainingAttachments("audio"))
        assertEquals(1, photos.remainingAttachments("video"))
        val tooManyAudio = photos.applyAction(ChatsAction.AddFiles(List(3) { audio }))
        assertEquals(photos.attachments, tooManyAudio.attachments)
        assertNotNull(tooManyAudio.errorMessage)
        val full = photos.applyAction(ChatsAction.AddFiles(listOf(video, audio, audio)))
        assertEquals(9, full.attachments.size)
        assertEquals(null, full.mediaIssue)
        assertEquals(0, full.remainingAttachments("video"))
        assertEquals(full.attachments, full.applyAction(video).attachments)
    }

    @Test fun catalogTotalTakesPrecedenceOverAHigherProviderImageLimit() {
        val state = modelState(ChatInputLimits(maxAttachments = 20, maxImages = 1500))
        assertEquals(20, state.remainingAttachments("image"))
        val rejected = state.applyAction(ChatsAction.AddFiles(List(21) { photo }))
        assertEquals(0, rejected.attachments.size)
        assertNotNull(rejected.errorMessage)
        val full = state.applyAction(ChatsAction.AddFiles(List(20) { photo }))
        assertEquals(20, full.attachments.size)
        assertEquals(null, full.mediaIssue)
        assertEquals(0, full.remainingAttachments("image"))
        assertEquals(0, full.remainingAttachments("video"))
        assertEquals(0, full.applyAction(saved).savedImages.size)
    }

    @Test fun catalogCanIncreasePhotoCountAndLimitTheTotalAcrossAllKinds() {
        val state = modelState(ChatInputLimits(maxAttachments = 8, maxImages = 8))
        assertEquals(8, state.remainingAttachments("image"))
        val seven = state.applyAction(ChatsAction.AddFiles(List(7) { photo }))
        assertEquals(7, seven.attachments.size)
        val full = seven.applyAction(saved)
        assertEquals(0, full.remainingAttachments("audio"))
        assertEquals(7, full.applyAction(audio).attachments.size)
        assertEquals(1, full.savedImages.size)
    }

    @Test fun urlHeadersAndPerClipDurationAreValidatedOnAddAndAfterModelSwitch() {
        val length = mediaUrlSize("audio/mp4", 4)
        val model = modelState(ChatInputLimits(maxInlineBytes = length, maxAudioDurationSeconds = 2))
        val clip = audio.copy(audioDurationUs = 2_000_000)
        val accepted = model.applyAction(clip)
        assertEquals(1, accepted.attachments.size)
        assertEquals(null, accepted.mediaIssue)
        assertEquals(1, accepted.applyAction(saved).savedImages.size)
        assertEquals(0, model.applyAction(clip.copy(audioDurationUs = 2_000_001)).attachments.size)
        val smaller = modelState(ChatInputLimits(maxInlineBytes = length - 1))
        assertEquals(0, smaller.applyAction(clip).attachments.size)
        assertNotNull(smaller.copy(attachments = accepted.attachments).mediaIssue)
        val shorter = modelState(ChatInputLimits(maxAudioDurationSeconds = 1))
        assertNotNull(shorter.copy(attachments = accepted.attachments).mediaIssue)
    }

    @Test fun imageOnlyKeepsSixLocalPhotosAndCatalogReferenceLimit() {
        val six = (1..6).fold(initial) { state, _ -> state.applyAction(photo) }
        assertEquals(6, six.attachments.size)
        assertEquals(6, six.applyAction(photo).attachments.size)
        val sevenReferences =
            (1..7).fold(six) { state, index ->
                state.applyAction(ChatsAction.UseImageForEdit(SavedImageReference("ref-$index")))
            }
        assertEquals(7, sevenReferences.savedImages.size)
        assertEquals(7, sevenReferences.applyAction(saved).savedImages.size)
        assertEquals(6, six.applyAction(audio).attachments.size)
        assertNotNull(six.applyAction(audio).errorMessage)
    }

    @Test fun mixedTurnCountsLocalFilesAndSavedReferencesTogether() {
        val fourPhotos = (1..4).fold(initial) { state, _ -> state.applyAction(photo) }
        val withAudio = fourPhotos.applyAction(audio)
        assertEquals(5, withAudio.attachments.size)
        assertEquals(5, withAudio.applyAction(photo).attachments.size)
        assertEquals(0, withAudio.applyAction(saved).savedImages.size)
        val savedFirst = fourPhotos.applyAction(saved)
        assertEquals(1, savedFirst.savedImages.size)
        assertEquals(4, savedFirst.applyAction(audio).attachments.size)
    }
}
