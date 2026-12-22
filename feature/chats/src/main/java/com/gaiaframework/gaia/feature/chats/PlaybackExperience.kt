package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState

/** Observe native queue evidence once per call. A muted or RTC-only session cannot fabricate a latency. */
internal class PlaybackExperience(
    initial: VoiceSessionState,
    private val metrics: ChatExperience,
) {
    private var observed = initial.sessionId?.takeIf { initial.firstPcmQueued || initial.firstPcmPlayoutMs != null }
    private var finish: ((Long?) -> Unit)? = null

    fun update(state: VoiceSessionState) {
        val id = state.sessionId
        if (id != observed && finish != null) {
            finish?.invoke(null)
            finish = null
        }
        if (id == null) return
        if (id != observed && (state.firstPcmQueued || state.firstPcmPlayoutMs != null)) {
            observed = id
            finish = metrics.beginPlayback()
        }
        if (state.firstPcmPlayoutMs != null || state.ended()) {
            finish?.invoke(state.firstPcmPlayoutMs)
            finish = null
        }
    }

    private fun VoiceSessionState.ended() = connection == VoiceConnectionState.FAILED || connection == VoiceConnectionState.IDLE
}
