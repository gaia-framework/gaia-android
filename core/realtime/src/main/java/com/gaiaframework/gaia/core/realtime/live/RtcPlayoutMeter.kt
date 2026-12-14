package com.gaiaframework.gaia.core.realtime.live

import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.serialization.json.JsonObject
import kotlin.math.sqrt

/** Keep the local meter separate from the existing room telemetry on the wire. */
internal data class RoomPlayback(
    val payload: JsonObject,
    val level: Float,
)

/** LiveKit and LiveKit Cloud both report the subscribed assistant track's inbound RTP statistics. */
internal class RtcPlayoutMeter {
    private var energy = Double.NaN
    private var duration = Double.NaN

    fun sample(
        inbound: Map<String, Any>,
        audible: Boolean,
    ): Float {
        val previousEnergy = energy
        val previousDuration = duration
        if (!audible) {
            energy = Double.NaN
            duration = Double.NaN
            return 0f
        }
        energy = inbound.statistic("totalAudioEnergy")
        duration = inbound.statistic("totalSamplesDuration")
        if (duration == previousDuration) return 0f
        // Some WebRTC builds expose cumulative energy instead of a current level.
        val level = inbound.statistic("audioLevel")
        val rms =
            when {
                level.isFinite() -> level
                duration > previousDuration && energy > previousEnergy -> sqrt((energy - previousEnergy) / (duration - previousDuration))
                else -> 0.0
            }
        return rms.asLevel()
    }

    private fun Double.asLevel() = if (isFinite()) coerceIn(0.0, 1.0).toFloat() else 0f

    private fun Map<String, Any>.statistic(key: String) = (get(key) as? Number)?.toDouble() ?: Double.NaN
}

internal fun VoiceSessionState.withRoomPlayback(
    before: VoiceSessionState,
    report: RoomPlayback?,
): VoiceSessionState {
    val audible =
        connection == VoiceConnectionState.ACTIVE &&
            !outputMuted &&
            !before.outputMuted &&
            playbackInterruptions == before.playbackInterruptions
    return copy(outputLevel = if (audible) report?.level ?: 0f else 0f)
}
