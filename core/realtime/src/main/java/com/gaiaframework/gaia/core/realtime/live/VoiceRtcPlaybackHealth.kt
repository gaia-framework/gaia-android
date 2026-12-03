package com.gaiaframework.gaia.core.realtime.live

import kotlinx.coroutines.delay

/** Missing receiver statistics are different from a quiet stream with valid statistics. */
internal class VoiceRtcPlaybackHealth {
    private var missingSince: Long? = null

    fun observe(
        receiverPresent: Boolean,
        nowMillis: Long,
    ): State {
        if (receiverPresent) {
            missingSince = null
            return State.READY
        }

        val since = missingSince ?: nowMillis.also { missingSince = it }

        return if (nowMillis - since >= 25_000) State.LOST else State.WAITING
    }

    enum class State { READY, WAITING, LOST }
}

/** The caller's existing startup timeout owns the budget; this never opens an audio control early. */
internal suspend fun awaitVoiceRtcReceiver(
    present: suspend () -> Boolean,
    stopped: () -> Boolean,
) {
    while (!stopped() && !present()) delay(100)

    check(!stopped()) { "Call ended before receiver preparation" }
}
