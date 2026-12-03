package com.gaiaframework.gaia.core.ui.voice

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/** Center both full-call channels for listening; the private archive and export stay untouched. */
@OptIn(UnstableApi::class)
class VoiceRecordingPlayer(
    private val context: Context,
    private val onCompleted: () -> Unit = {},
) {
    private var player: ExoPlayer? = null
    var preparing by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun toggle(
        url: String,
        onCompleted: () -> Unit = this.onCompleted,
        onFailed: () -> Unit = {},
    ) {
        try {
            val active = player

            when {
                active == null -> prepare(url, onCompleted, onFailed)
                preparing -> Unit
                active.isPlaying -> active.pause()
                else -> {
                    if (active.playbackState == Player.STATE_ENDED) active.seekTo(0)
                    active.play()
                }
            }
        } catch (_: Exception) {
            fail(player, onFailed)
        }
    }

    private fun prepare(
        url: String,
        onCompleted: () -> Unit,
        onFailed: () -> Unit,
    ) {
        error = null
        preparing = true
        val renderers =
            object : DefaultRenderersFactory(context) {
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioOutputPlaybackParameters: Boolean,
                ): AudioSink =
                    DefaultAudioSink
                        .Builder(context)
                        .setAudioProcessors(arrayOf(voiceRecordingChannelMixer()))
                        .build()
            }
        val next = ExoPlayer.Builder(context, renderers).build()
        player = next
        next.setAudioAttributes(
            AudioAttributes
                .Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                .build(),
            true,
        )
        next.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (player !== next) return
                    preparing = playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_ENDED) {
                        playing = false
                        onCompleted()
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (player === next) playing = isPlaying
                }

                override fun onPlayerError(error: PlaybackException) {
                    fail(next, onFailed)
                }
            },
        )
        next.setMediaItem(MediaItem.fromUri(url))
        next.prepare()
        next.play()
    }

    private fun fail(
        failed: ExoPlayer?,
        onFailed: () -> Unit,
    ) {
        if (player !== failed) return
        player = null
        preparing = false
        playing = false
        error = "Audio playback is temporarily unavailable."
        failed?.let { runCatching { it.release() } }
        onFailed()
    }

    fun dispose() {
        val old = player
        player = null
        preparing = false
        playing = false
        old?.let { runCatching { it.release() } }
    }
}

@OptIn(UnstableApi::class)
internal fun voiceRecordingChannelMixer() =
    ChannelMixingAudioProcessor().apply {
        // Mono recordings pass through; both full-call channels are centered without amplification.
        putChannelMixingMatrix(ChannelMixingMatrix(1, 1, floatArrayOf(1f)))
        putChannelMixingMatrix(ChannelMixingMatrix(2, 2, floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f)))
    }
