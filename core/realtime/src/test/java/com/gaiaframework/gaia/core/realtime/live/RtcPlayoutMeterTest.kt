package com.gaiaframework.gaia.core.realtime.live

import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class RtcPlayoutMeterTest {
    private val active = VoiceSessionState(connection = VoiceConnectionState.ACTIVE)

    @Test fun liveKitLevelReturnsToSilenceWhenTheTrackStopsAdvancing() {
        val meter = RtcPlayoutMeter()
        val inbound = mapOf("audioLevel" to 0.45, "totalSamplesDuration" to 2.0)
        assertEquals(0.45f, meter.sample(inbound, true))
        assertEquals(0f, meter.sample(inbound, true))
        assertEquals(0f, meter.sample(mapOf("audioLevel" to 0.7), false))
        assertEquals(0f, meter.sample(emptyMap(), true))
        assertEquals(0f, meter.sample(mapOf("audioLevel" to Double.NaN), true))
    }

    @Test fun liveKitEnergyDeltasSupportRoomsWithoutInstantaneousLevels() {
        val meter = RtcPlayoutMeter()

        fun level(
            energy: Double,
            duration: Double,
        ) = meter.sample(mapOf("totalAudioEnergy" to energy, "totalSamplesDuration" to duration), true)
        assertEquals(0f, level(1.0, 2.0))
        assertEquals(0.5f, level(1.0625, 2.25))
        assertEquals(0f, level(1.0625, 2.5))
        assertEquals(0f, level(0.1, 0.5))
        assertEquals(0f, meter.sample(mapOf("totalAudioEnergy" to 5.0, "totalSamplesDuration" to 9.5), false))
        assertEquals(0f, level(5.1, 9.75))
    }

    @Test fun interruptedOrMutedPlaybackCannotReappearThroughStaleRtcReports() {
        val report = RoomPlayback(JsonObject(emptyMap()), 0.7f)
        val speaking = active.withRoomPlayback(active, report)
        assertEquals(0.7f, speaking.outputLevel)
        assertEquals(0f, speaking.withRoomPlayback(speaking, null).outputLevel)
        assertEquals(0f, speaking.copy(outputMuted = true).withRoomPlayback(speaking, report).outputLevel)
        assertEquals(0f, speaking.copy(playbackInterruptions = 1).withRoomPlayback(speaking, report).outputLevel)
        assertEquals(0f, speaking.copy(connection = VoiceConnectionState.INTERRUPTED).withRoomPlayback(speaking, report).outputLevel)
    }
}
