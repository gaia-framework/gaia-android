package com.gaiaframework.gaia.core.realtime.live

import com.gaiaframework.gaia.core.domain.voice.SavedVoiceCall
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import retrofit2.HttpException

/** Only count post-hangup reads. Active calls and reconnects have no time limit. */
internal class SavedVoiceRefresh {
    private var reads = 0
    private var failures = 0

    suspend fun poll(
        current: () -> Boolean,
        active: () -> Boolean,
        read: suspend () -> Result<SavedVoiceCall?>,
    ) {
        while (currentCoroutineContext().isActive && current()) {
            // A read begun before hangup cannot substitute for the first post-call read.
            val inCall = active()
            if (!shouldContinue(inCall, read())) break
            delay(2_000)
        }
    }

    fun shouldContinue(
        active: Boolean,
        result: Result<SavedVoiceCall?>,
    ): Boolean {
        if (active) return true
        val http = result.exceptionOrNull() as? HttpException
        if (http?.code() in setOf(401, 403, 404, 410)) return false
        val saved = result.getOrNull()
        reads++
        failures = if (saved == null) failures + 1 else 0
        // Two-second cadence. Bound failed reads and a server stuck in finalization.
        if (failures >= 3 || reads >= 30) return false
        return saved == null || !settled(saved)
    }

    private fun settled(saved: SavedVoiceCall): Boolean {
        val session = saved.snapshot
        if (session.status != "closed" && session.status != "failed") return false
        if (session.recordingStatus in setOf("active", "finalizing") || saved.recordings.any { it.status == "finalizing" }) return false
        // Older hosts may omit the recording state. Give their final segments time to appear.
        if (session.recordingStatus == null && reads < 3) return false
        return session.tasks.none { it.runId.isNullOrBlank() && it.status in setOf("awaiting_context", "claimed", "dispatched") }
    }
}
