package com.gaiaframework.gaia.core.realtime.live

import kotlinx.coroutines.CoroutineScope

data class LivePlaybackPosition(
    val playedSamples: Long,
    val queuedSamples: Long,
    val discardedSamples: Long,
    val firstPlayoutMs: Long? = null,
)

interface LiveVoiceAudio {
    fun start()

    fun setMuted(muted: Boolean)

    /** Transfers ownership on success. A full output queue leaves the caller's bytes untouched. */
    fun tryPlay(bytes: ByteArray): Boolean

    fun play(bytes: ByteArray) {
        check(tryPlay(bytes)) { LIVE_PLAYBACK_RETRY }
    }

    fun position(): LivePlaybackPosition

    fun clearPlayback()

    fun stop()
}

fun interface LiveVoiceAudioFactory {
    fun create(
        scope: CoroutineScope,
        onCapture: suspend (ByteArray) -> Boolean,
        onFailure: (String) -> Unit,
        onLevels: (Float, Float) -> Unit,
    ): LiveVoiceAudio
}
