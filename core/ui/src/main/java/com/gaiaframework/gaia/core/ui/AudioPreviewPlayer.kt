package com.gaiaframework.gaia.core.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A failed/obsolete player is never reused by a later tap or URL binding. */
class AudioPreviewPlayer(
    private val factory: () -> MediaPlayer = ::newAudioPlayer,
    private val onCompleted: () -> Unit = {},
) {
    private var player: MediaPlayer? = null
    var preparing by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun toggle(url: String) {
        if (preparing) return
        try {
            val active = player

            if (active == null) {
                prepare(url)
            } else if (active.isPlaying) {
                active.pause()
                playing = false
            } else {
                active.start()
                playing = true
            }
        } catch (_: Exception) {
            fail(player)
        }
    }

    private fun prepare(url: String) {
        error = null
        preparing = true
        val next = factory()
        player = next
        next.setOnPreparedListener { current ->
            if (player === current) {
                preparing = false
                try {
                    current.start()
                    playing = true
                } catch (_: IllegalStateException) {
                    fail(current)
                }
            }
        }
        next.setOnCompletionListener {
            if (player === it) {
                playing = false
                onCompleted()
            }
        }
        next.setOnErrorListener { current, _, _ ->
            fail(current)
            true
        }
        next.setDataSource(url)
        next.prepareAsync()
    }

    private fun fail(failed: MediaPlayer?) {
        if (player !== failed) return
        player = null
        preparing = false
        playing = false
        error = "Audio playback is temporarily unavailable."
        failed?.let { runCatching { it.release() } }
    }

    fun dispose() {
        val old = player
        player = null
        preparing = false
        playing = false
        old?.let { runCatching { it.release() } }
    }
}

private fun newAudioPlayer(): MediaPlayer =
    MediaPlayer().apply {
        setAudioAttributes(
            AudioAttributes
                .Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .build(),
        )
    }
