package com.gaiaframework.gaia.core.ui

import android.util.Base64
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ChatAudioDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun readsAndPlaysEverySupportedFormat() =
        runBlocking {
            for ((ext, mime) in chatAudioMimeTypes) {
                val name = "sample.$ext"
                val audio =
                    instrumentation.context.assets
                        .open("chat-audio/$name")
                        .use { readChatAudioStream(name, mime, it) }
                assertEquals(name, audio.name)
                assertEquals(mime, audio.mime)
                if (ext == "wav") assertTrue("WAV duration missing", (audio.durationUs ?: 0L) > 0L)
                val url = "data:$mime;base64," + Base64.encodeToString(audio.bytes, Base64.NO_WRAP)
                val uri = resolveChatMediaUri(null, null, url, "audio")
                val finished = CountDownLatch(1)
                var error: PlaybackException? = null
                lateinit var player: ExoPlayer
                instrumentation.runOnMainSync {
                    player = ExoPlayer.Builder(instrumentation.context).build()
                    player.volume = 0f
                    player.addListener(
                        object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_ENDED) finished.countDown()
                            }

                            override fun onPlayerError(playbackError: PlaybackException) {
                                error = playbackError
                                finished.countDown()
                            }
                        },
                    )
                    player.setMediaItem(MediaItem.fromUri(uri))
                    player.prepare()
                    player.play()
                }
                try {
                    assertTrue("Playback timed out for $ext", finished.await(10L, TimeUnit.SECONDS))
                    assertEquals("Playback failed for $ext", null, error?.errorCodeName)
                } finally {
                    instrumentation.runOnMainSync { player.release() }
                }
            }
        }

    @Test
    fun rejectsVideoTrackEvenWhenDocumentProviderLabelsItAudio() =
        runBlocking {
            val result =
                runCatching {
                    instrumentation.context.assets.open("chat-audio/with-video.webm").use {
                        readChatAudioStream("voice.webm", "audio/webm", it)
                    }
                }
            assertTrue(result.exceptionOrNull() is AudioSelectionException)
        }
}
