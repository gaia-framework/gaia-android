package com.gaiaframework.gaia.core.realtime.live

import kotlinx.coroutines.CoroutineScope

data class LivePlaybackPosition(
    val playedSamples: Long,
    val queuedSamples: Long,
    val discardedSamples: Long,
)

interface LiveVoiceAudio {
    fun start()

    fun setMuted(muted: Boolean)

    fun play(bytes: ByteArray)

    fun position(): LivePlaybackPosition

    fun clearPlayback()

    fun stop()
}

interface LiveVoiceAudioFactory {
    fun create(
        scope: CoroutineScope,
        onCapture: (ByteArray) -> Boolean,
        onFailure: (String) -> Unit,
        onLevels: (Float, Float) -> Unit,
    ): LiveVoiceAudio
}
