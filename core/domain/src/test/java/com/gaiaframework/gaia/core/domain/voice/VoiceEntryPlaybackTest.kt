package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MessageVoice
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceEntryReplay
import com.gaiaframework.gaia.core.model.VoiceSessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceEntryPlaybackTest {
    private val repository = mockk<VoiceRepository>()
    private val media = mockk<MediaRepository>()
    private val call = MutableStateFlow(VoiceSessionState())
    private val updates =
        kotlinx.coroutines.flow.MutableSharedFlow<com.gaiaframework.gaia.core.model.VoiceClipUpdate>(
            extraBufferCapacity = 4,
        )
    private val sessions =
        mockk<VoiceSessions> {
            every { state } returns call
            every { clipUpdates } returns updates
        }
    private val playback = VoiceEntryPlayback(repository, media, sessions)
    private val message =
        ConversationMessage(
            "message",
            1,
            "assistant",
            null,
            emptyList(),
            null,
            "conversation",
            MessageVoice("session", "spoken", entryId = "entry"),
        )
    private val available = VoiceEntryReplay("session", "entry", "message", 3, "partial", null, "media", null)
    private val saved = MediaItem("media", "Recording", "audio", "https://media.example/clip.wav", null, status = "ready")

    @Test
    fun finalizedPartialClipUsesRefreshedOriginalAudioAndReturnsToPlay() =
        runTest {
            coEvery { repository.entryReplay("session", "entry") } returnsMany
                listOf(
                    available.copy(status = "preparing", revision = 2, mediaId = null),
                    available,
                )
            coEvery { media.media("media") } returns saved
            playback.play(this, message)
            advanceUntilIdle()
            assertTrue(
                playback.state.value.notice
                    .orEmpty()
                    .contains("Partial"),
            )
            assertTrue(playback.state.value.url == saved.previewUrl)
            playback.ended(playback.state.value.revision)
            assertNull(playback.state.value.url)
            coVerify(exactly = 2) { repository.entryReplay("session", "entry") }
        }

    @Test
    fun matchingClipUpdateWakesReplayButUnrelatedUpdatesDoNot() =
        runTest {
            coEvery { repository.entryReplay("session", "entry") } returnsMany
                listOf(available.copy(status = "preparing"), available)
            coEvery { media.media("media") } returns saved
            playback.play(this, message)
            runCurrent()
            updates.emit(
                com.gaiaframework.gaia.core.model
                    .VoiceClipUpdate("another-session", "entry"),
            )
            runCurrent()
            coVerify(exactly = 1) { repository.entryReplay("session", "entry") }
            updates.emit(
                com.gaiaframework.gaia.core.model
                    .VoiceClipUpdate("session", "entry"),
            )
            runCurrent()
            assertTrue(playback.state.value.url == saved.previewUrl)
            assertTrue(testScheduler.currentTime == 0L)
        }

    @Test
    fun activeCallBlocksReplayBeforeAnyNetworkRequest() =
        runTest {
            call.value = VoiceSessionState(connection = VoiceConnectionState.ACTIVE)
            playback.play(this, message)
            advanceUntilIdle()
            assertTrue(
                playback.state.value.notice
                    .orEmpty()
                    .contains("End the active"),
            )
            coVerify(exactly = 0) { repository.entryReplay(any(), any()) }
        }

    @Test
    fun startingCallCancelsPendingReplay() =
        runTest {
            playback.bind(backgroundScope)
            coEvery { repository.entryReplay("session", "entry") } returns available.copy(status = "preparing")
            playback.play(this, message)
            runCurrent()
            call.value = VoiceSessionState(connection = VoiceConnectionState.CONNECTING)
            runCurrent()
            assertFalse(playback.state.value.loading)
            assertNull(playback.state.value.url)
            coVerify(exactly = 0) { media.media(any()) }
        }

    @Test
    fun ownershipMismatchNeverDownloadsAudio() =
        runTest {
            coEvery { repository.entryReplay("session", "entry") } returns available.copy(entryId = "another-entry")
            playback.play(this, message)
            advanceUntilIdle()
            assertNull(playback.state.value.url)
            coVerify(exactly = 0) { media.media(any()) }
        }

    @Test
    fun decreasingClipRevisionNeverDownloadsAudio() =
        runTest {
            coEvery { repository.entryReplay("session", "entry") } returnsMany
                listOf(
                    available.copy(status = "preparing", revision = 4),
                    available,
                )
            playback.play(this, message)
            advanceUntilIdle()
            assertNull(playback.state.value.url)
            coVerify(exactly = 0) { media.media(any()) }
        }

    @Test
    fun insecureOrWrongMediaCannotBePlayed() =
        runTest {
            coEvery { repository.entryReplay("session", "entry") } returns available
            coEvery { media.media("media") } returns saved.copy(previewUrl = "http://media.example/clip.wav")
            playback.play(this, message)
            advanceUntilIdle()
            assertNull(playback.state.value.url)
            coEvery { media.media("media") } returns saved.copy(id = "unrelated")
            playback.play(this, message)
            advanceUntilIdle()
            assertNull(playback.state.value.url)
        }

    @Test
    fun pollingHasFiniteDeadlineAndCancellationCannotResurrectAudio() =
        runTest {
            coEvery { repository.entryReplay("session", "entry") } returns available.copy(status = "preparing")
            playback.play(this, message)
            advanceUntilIdle()
            assertFalse(playback.state.value.loading)
            assertNull(playback.state.value.url)
            playback.play(this, message)
            runCurrent()
            playback.stop()
            advanceUntilIdle()
            assertNull(playback.state.value.notice)
            assertNull(playback.state.value.url)
        }
}
