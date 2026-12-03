package com.gaiaframework.gaia

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** Observe server-accepted RTC statistics without a production audio hook or fallback. */
internal object NativeVoiceServiceRtcObservation {
    fun awaitPlaying(
        fixture: NativeVoiceLiveFixture,
        sessionId: String,
    ): JSONObject =
        runBlocking {
            withTimeout(20_000) {
                var current = read(fixture, sessionId)

                while (current?.optBoolean("playing") != true || current.optDouble("playbackSeconds") <= 1.0) {
                    delay(200)
                    current = read(fixture, sessionId)
                }
                current
            }
        }

    fun assertAdvanced(
        fixture: NativeVoiceLiveFixture,
        sessionId: String,
        before: JSONObject,
    ) {
        val after =
            runBlocking {
                withTimeout(20_000) {
                    var current = read(fixture, sessionId)

                    while (current == null ||
                        current.optLong("reportedAt") <= before.getLong("reportedAt") ||
                        current.optDouble("playbackSeconds") <= before.getDouble("playbackSeconds")
                    ) {
                        delay(200)
                        current = read(fixture, sessionId)
                    }
                    current
                }
            }
        for (field in listOf("mediaGeneration", "room", "assistantTrackId", "microphoneTrackId", "epoch")) {
            assertEquals("RTC identity changed: $field", before.get(field), after.get(field))
        }

        assertEquals("rtc_track_statistics", after.getString("provenance"))
        assertTrue(after.getDouble("playbackSeconds") > before.getDouble("playbackSeconds"))
        assertTrue(System.currentTimeMillis() - after.getLong("reportedAt") < 30_000)
    }

    private fun read(
        fixture: NativeVoiceLiveFixture,
        sessionId: String,
    ): JSONObject? {
        val request =
            Request
                .Builder()
                .url(fixture.connection.configuration.apiBaseUrl + "voice/sessions/" + sessionId)
                .build()
        return fixture.connection.client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "RTC session observation failed" }
            JSONObject(response.body.string()).getJSONObject("session").optJSONObject("rtcPlayback")
        }
    }
}
