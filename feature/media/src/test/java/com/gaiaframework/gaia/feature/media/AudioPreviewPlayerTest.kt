package com.gaiaframework.gaia.feature.media

import android.media.MediaPlayer
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPreviewPlayerTest {
    @Test fun `async error releases the failed player and retry constructs a new one`() {
        val first = mockk<MediaPlayer>(relaxed = true)
        val second = mockk<MediaPlayer>(relaxed = true)
        val error = slot<MediaPlayer.OnErrorListener>()
        every { first.setOnErrorListener(capture(error)) } returns Unit
        var calls = 0
        val playback = AudioPreviewPlayer(factory = { if (calls++ == 0) first else second })
        playback.toggle("https://storage.test/audio")

        assertTrue(playback.preparing)
        error.captured.onError(first, 1, 0)
        assertFalse(playback.preparing)
        assertFalse(playback.playing)
        assertNotNull(playback.error)
        verify(exactly = 1) { first.release() }
        playback.toggle("https://storage.test/audio")
        assertTrue(playback.preparing)
        error.captured.onError(first, 1, 0)
        assertTrue(playback.preparing)
        verify(exactly = 1) { second.prepareAsync() }
        verify(exactly = 0) { first.start() }
        verify(exactly = 0) { second.release() }
        playback.dispose()
    }

    @Test fun `disposed player's late prepared callback cannot start playback`() {
        val player = mockk<MediaPlayer>(relaxed = true)
        val prepared = slot<MediaPlayer.OnPreparedListener>()
        every { player.setOnPreparedListener(capture(prepared)) } returns Unit
        val playback = AudioPreviewPlayer(factory = { player })
        playback.toggle("https://storage.test/audio")
        playback.dispose()
        prepared.captured.onPrepared(player)
        verify(exactly = 0) { player.start() }
        verify(exactly = 1) { player.release() }

        assertFalse(playback.playing)
    }

    @Test fun `invalid player state on a later tap is caught released and retryable`() {
        val player = mockk<MediaPlayer>(relaxed = true)
        val prepared = slot<MediaPlayer.OnPreparedListener>()
        every { player.setOnPreparedListener(capture(prepared)) } returns Unit
        every { player.isPlaying } throws IllegalStateException("invalid")
        val playback = AudioPreviewPlayer(factory = { player })
        playback.toggle("https://storage.test/audio")
        prepared.captured.onPrepared(player)
        playback.toggle("https://storage.test/audio")

        assertFalse(playback.playing)
        assertNotNull(playback.error)
        verify(exactly = 1) { player.release() }
    }
}
