package com.gaiaframework.gaia

import android.os.SystemClock
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import kotlinx.coroutines.delay
import okhttp3.Request
import org.json.JSONObject

internal data class NativeVoiceResultArchiveExpectation(
    val sessionId: String,
    val caption: VoiceCaption,
    val startMs: Double,
    val endMs: Double,
    val observation: JSONObject,
)

/** Playback/caption observation precedes the next request; finalized archive admission follows EndCall. */
internal object NativeVoiceResultArchiveVerifier {
    suspend fun verify(fixture: NativeVoiceLiveFixture) {
        for (expected in fixture.pendingResultSpeechArchives) {
            check(
                fixture.viewModel.sessionState.value.connection == VoiceConnectionState.IDLE,
            ) { "Result archive verification requires EndCall" }
            val started = SystemClock.elapsedRealtime()
            var diagnostic =
                JSONObject()
                    .put(
                        "stage",
                        "archive_after_end",
                    ).put("entryRevision", expected.caption.revision)
                    .put("entryEpoch", expected.caption.epoch)
            try {
                while (true) {
                    check(SystemClock.elapsedRealtime() - started <= 45_000) { "Saved result archive not ready within 45 seconds" }

                    val before = snapshot(fixture, expected.sessionId)
                    val session = before.getJSONObject("session")

                    check(session.getString("sessionId") == expected.sessionId) { "Result archive session changed" }

                    val status = session.getString("status")
                    diagnostic.put("sessionStatus", status)

                    check(status != "failed") { "Result archive session failed" }

                    if (status != "closed") {
                        delay(250)
                        continue
                    }
                    closedEntry(before, expected)

                    val replay = fixture.voices.entryReplay(expected.sessionId, expected.caption.id)
                    diagnostic.put("clipStatus", replay.status).put("clipScope", replay.scope).put("mediaPresent", replay.mediaId != null)
                    val covered = readyReplay(replay, expected)

                    if (!covered) {
                        delay(250)
                        continue
                    }

                    val coverage = checkNotNull(replay.coverage)
                    diagnostic
                        .put(
                            "expectedIntervalCovered",
                            covered,
                        ).put("gaps", coverage.gaps.size)
                        .put("coverageStart", coverage.startSample)
                        .put("coverageEnd", coverage.endSample)
                    val after = snapshot(fixture, expected.sessionId)
                    closedEntry(after, expected)

                    check(
                        after.getJSONObject("session").getInt("epoch") == session.getInt("epoch") &&
                            after.getJSONObject("session").getInt("generation") == session.getInt("generation"),
                    ) { "Closed result archive owner changed" }
                    expected.observation
                        .put(
                            "archiveStage",
                            "verified_after_end",
                        ).put("expectedCaptionIntervalCovered", true)
                        .put("clipStatus", replay.status)
                        .put("clipGaps", coverage.gaps.size)
                        .put("archiveWaitMs", SystemClock.elapsedRealtime() - started)
                    fixture.diagnostics.add("resultSpeechArchive=" + diagnostic.toString())
                    break
                }
            } catch (error: Throwable) {
                fixture.diagnostics.add("resultSpeechArchiveFailure=" + diagnostic.toString())
                throw error
            }
        }
    }

    private fun snapshot(
        fixture: NativeVoiceLiveFixture,
        sessionId: String,
    ): JSONObject {
        val url =
            fixture.connection.configuration.apiBaseUrl
                .trimEnd('/') + "/voice/sessions/$sessionId"
        return fixture.connection.client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.isSuccessful) { "Closed result interval snapshot unavailable" }
            JSONObject(response.body.string())
        }
    }

    fun readyReplay(
        replay: com.gaiaframework.gaia.core.model.VoiceEntryReplay,
        expected: NativeVoiceResultArchiveExpectation,
    ): Boolean {
        check(
            replay.scope == "message" &&
                replay.sessionId == expected.sessionId &&
                replay.entryId == expected.caption.id &&
                replay.revision?.toLong() == expected.caption.revision,
        ) { "Saved result archive identity changed" }
        if (replay.status == "preparing") return false

        check(NativeVoiceResultSpeechJourney.replayMatches(replay, expected.sessionId, expected.caption)) {
            "Saved result archive identity/media invalid"
        }

        val coverage = replay.coverage

        check(coverage != null) { "Saved result archive coverage missing" }

        val covered =
            NativeVoiceResultIntervalCoverage.covers(
                expected.startMs,
                expected.endMs,
                coverage.startSample,
                coverage.endSample,
                coverage.sampleRate,
                coverage.gaps.map {
                    it.startSample to
                        it.endSample
                },
            )
        check(covered) { "Saved result spoken interval has missing source coverage" }

        return true
    }

    fun closedEntry(
        response: JSONObject,
        expected: NativeVoiceResultArchiveExpectation,
    ): JSONObject {
        val session = response.getJSONObject("session")

        check(session.getString("sessionId") == expected.sessionId && session.getString("status") == "closed") {
            "Saved result session is not closed"
        }

        val entries = response.getJSONArray("entries")
        val entry = (0 until entries.length()).map { entries.getJSONObject(it) }.singleOrNull { it.getString("id") == expected.caption.id }

        check(
            entry != null &&
                entry.getInt("epoch") == expected.caption.epoch &&
                entry.getLong("revision") == expected.caption.revision &&
                entry.getString("text") == expected.caption.text,
        ) { "Saved result caption missing or changed" }
        check(
            entry.opt("startMs") is Number &&
                entry.opt("endMs") is Number &&
                entry.getDouble("startMs") == expected.startMs &&
                entry.getDouble("endMs") == expected.endMs &&
                NativeVoiceResultIntervalCoverage.validTimes(expected.startMs, expected.endMs),
        ) { "Saved result caption timing missing or changed" }
        return entry
    }
}
