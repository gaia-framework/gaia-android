package com.gaiaframework.gaia.core.realtime.live

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject

class AndroidLiveVoiceAudioFactory
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : LiveVoiceAudioFactory {
        override fun create(
            scope: CoroutineScope,
            onCapture: suspend (ByteArray) -> Boolean,
            onFailure: (String) -> Unit,
            onLevels: (Float, Float) -> Unit,
        ): LiveVoiceAudio = LiveAudioController(context, scope, onCapture, onFailure, onLevels)
    }

/** Device/focus lifecycle composes independent capture and playback consumers. */
internal class LiveAudioController(
    context: Context,
    scope: CoroutineScope,
    onCapture: suspend (ByteArray) -> Boolean,
    onFailure: (String) -> Unit,
    private val onLevels: (Float, Float) -> Unit,
) : LiveVoiceAudio {
    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val capture = LiveCommunicationsCapture(scope, onCapture, onFailure) { onLevels(it, -1f) }
    private val playback = LiveAudioPlayback(scope, onFailure) { onLevels(-1f, it) }
    private var ownsFocus = false
    private val focus by lazy {
        AudioFocusRequest
            .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build())
            .setOnAudioFocusChangeListener { change -> if (change < 0) onFailure("Audio focus was interrupted.") }
            .build()
    }

    override fun start() {
        stop()
        check(manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { "Another app owns audio focus." }
        ownsFocus = true
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        runCatching {
            playback.start()
            capture.start()
        }.onFailure {
            stop()
            throw it
        }
    }

    override fun setMuted(muted: Boolean) = capture.setMuted(muted)

    override fun tryPlay(bytes: ByteArray) = playback.tryPlay(bytes)

    override fun position(): LivePlaybackPosition = playback.position()

    override fun clearPlayback() = playback.clear()

    override fun stop() {
        capture.stop()
        playback.clear()
        if (ownsFocus) {
            manager.abandonAudioFocusRequest(focus)
            manager.mode = AudioManager.MODE_NORMAL
            ownsFocus = false
        }
        onLevels(0f, 0f)
    }
}
