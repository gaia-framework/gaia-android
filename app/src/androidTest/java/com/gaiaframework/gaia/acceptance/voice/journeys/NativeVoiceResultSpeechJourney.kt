package com.gaiaframework.gaia

import android.os.SystemClock
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** A bounded fixture gate, not a provider-turn end marker or an audible-completion assertion. */
internal class NativeVoiceResultSpeechJourney(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeVoiceLiveFixture,
) {
    private val session = checkNotNull(fixture.viewModel.sessionState.value.sessionId)
    private val initial = runBlocking { fixture.voices.session(session) }
    private val captions =
        fixture.viewModel.sessionState.value.captions
            .associateBy { it.id }
    private val rtc = fixture.audio.inputStarted == 0L
    private val activity = if (rtc) NativeVoiceRtcAudioProbe.resultActivity else fixture.audio.resultActivity
    private val generation = if (rtc) NativeVoiceRtcAudioProbe.resultGeneration else fixture.audio.resultGeneration
    private val baseline = activity.snapshot()
    private val started = SystemClock.elapsedRealtime()
    private val initialClears = fixture.audio.playbackClears.get()
    private val initialDiscarded = fixture.audio.lastPosition.discardedSamples
    private val initialGeneration = generation.get()

    fun await(runId: String) {
        val gate =
            NativeVoiceResultSpeechGate(
                initial.epoch,
                initialClears,
                initialDiscarded,
                initialGeneration,
                baseline.voicedFrames,
                SystemClock.elapsedRealtime(),
            )
        val task =
            fixture.presentedReview.value.tasks
                .single { it.run.id == runId }
        check(task.run.status == RunStatus.COMPLETED) { "Result observation requires the exact completed Run" }

        val values =
            task.partialContent
                .mapNotNull { content ->
                    if (content.type != "tool_invocation" || content.displayResult == null) return@mapNotNull null

                    val value = JSONObject(content.displayResult.toString()).optJSONObject("value") ?: return@mapNotNull null

                    when {
                        value.has("verificationCode") -> value.getString("verificationCode")
                        value.has("result") -> value.get("result").toString()
                        else -> null
                    }
                }.distinct()
        check(values.size == 1) { "Exact canonical verification result unavailable" }

        val expected = values.single()
        var lastPoll = 0L
        var matched: VoiceCaption? = null
        var timedEntry: JSONObject? = null
        var diagnostic = JSONObject().put("stage", "active_wait")
        val proof = NativeVoiceResultSpeechProof()

        try {
            compose.waitUntil(45_000) {
                val now = SystemClock.elapsedRealtime()

                if (now - lastPoll < 250) return@waitUntil false
                lastPoll = now

                val state = fixture.viewModel.sessionState.value
                val caption =
                    state.captions.lastOrNull { candidate ->
                        candidate.speaker == "assistant" &&
                            candidate.epoch == initial.epoch &&
                            NativeVoiceResultCaptionMatcher.matches(freshText(candidate, captions[candidate.id]), expected)
                    }
                matched = caption
                val observed = activity.snapshot()
                val position = fixture.audio.lastPosition
                val identity =
                    caption?.let {
                        "${it.id}/${it.revision}/" +
                            state.captions
                                .filter { entry ->
                                    entry.speaker == "assistant"
                                }.joinToString { entry -> "${entry.id}/${entry.revision}" }
                    }
                diagnostic =
                    JSONObject()
                        .put("stage", "active_wait")
                        .put("captionMatched", caption != null)
                        .put("revision", caption?.revision)
                        .put(
                            "epoch",
                            caption?.epoch,
                        ).put("frames", observed.frames)
                        .put("voicedFrames", observed.voicedFrames)
                        .put("nonzeroFrames", observed.nonzeroFrames)
                        .put(
                            "lastFrameAgeMs",
                            now - observed.lastFrameMs,
                        ).put("lastVoicedAgeMs", now - observed.lastVoicedMs)
                        .put("invalidFormat", observed.invalid)
                        .put(
                            "active",
                            state.connection == VoiceConnectionState.ACTIVE,
                        ).put("outputMuted", state.outputMuted)
                        .put("played", position.playedSamples)
                        .put("queued", position.queuedSamples)
                        .put(
                            "discarded",
                            position.discardedSamples,
                        ).put("clears", fixture.audio.playbackClears.get())
                        .put("generation", generation.get())
                val quiet =
                    gate.observe(
                        NativeVoiceResultSpeechGate.Observation(
                            now,
                            state.connection == VoiceConnectionState.ACTIVE && state.sessionId == session && !state.outputMuted,
                            caption?.epoch ?: initial.epoch,
                            fixture.audio.playbackClears.get(),
                            position.discardedSamples,
                            generation.get(),
                            identity,
                            if (rtc) observed.frames else position.playedSamples,
                            if (rtc) 0 else position.queuedSamples,
                            observed,
                        ),
                    )
                val wasReady = proof.current(quiet, identity, observed.voicedFrames)
                diagnostic.put("quiet", quiet).put("currentTimedProof", wasReady)

                if (quiet && caption != null && !wasReady) {
                    runBlocking {
                        withContext(Dispatchers.IO) {
                            val current = fixture.voices.session(session)

                            check(
                                current.epoch == initial.epoch && current.generation == initial.generation && current.status == "active",
                            ) {
                                "Result observation session changed"
                            }

                            val saved = current.captions.singleOrNull { it.id == caption.id }

                            if (saved?.revision == caption.revision) {
                                val raw = rawEntry(caption)
                                val valid =
                                    raw != null &&
                                        NativeVoiceResultIntervalCoverage.validTimes(raw.getDouble("startMs"), raw.getDouble("endMs"))
                                diagnostic.put("timedEntryCurrent", raw != null).put("timedIntervalValid", valid)
                                if (valid) {
                                    timedEntry = raw
                                    proof.save(checkNotNull(identity), observed.voicedFrames)
                                }
                            }
                        }
                    }
                }
                quiet && wasReady
            }
        } catch (error: Throwable) {
            fixture.diagnostics.add("resultSpeechFailure=" + diagnostic.toString())
            throw error
        }

        fixture.diagnostics.add("resultSpeechActive=" + diagnostic.toString())

        val observedCaption = checkNotNull(matched)
        val raw = checkNotNull(timedEntry)
        val observation =
            JSONObject()
                .put(
                    "runId",
                    runId,
                ).put("entryId", checkNotNull(matched).id)
                .put("revision", matched?.revision)
                .put("epoch", initial.epoch)
                .put("observation", "result_caption_saved_playback_quiescence")
                .put("quietWindowMs", 2_000)
                .put(
                    "elapsedMs",
                    SystemClock.elapsedRealtime() - started,
                ).put("archiveStage", "pending_after_end")
                .put("expectedCaptionIntervalCovered", false)
                .put("fullWordCoverageQualified", false)
                .put("audibleCompletionQualified", false)
                .put("boundary", if (rtc) "SDK decoded callbacks after blocking writes" else "native reported played samples")
                .put("nonzeroFrames", activity.snapshot().nonzeroFrames - baseline.nonzeroFrames)
        fixture.resultSpeechObservations.add(observation)
        fixture.pendingResultSpeechArchives.add(
            NativeVoiceResultArchiveExpectation(session, observedCaption, raw.getDouble("startMs"), raw.getDouble("endMs"), observation),
        )
    }

    private fun rawEntry(caption: VoiceCaption): JSONObject? {
        val url =
            fixture.connection.configuration.apiBaseUrl
                .trimEnd('/') + "/voice/sessions/$session"
        return fixture.connection.client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.isSuccessful) { "Result interval snapshot unavailable" }
            resultEntry(JSONObject(response.body.string()), session, initial.epoch, initial.generation, caption)
        }
    }

    companion object {
        fun replayMatches(
            replay: com.gaiaframework.gaia.core.model.VoiceEntryReplay,
            sessionId: String,
            caption: VoiceCaption,
        ): Boolean =
            replay.scope == "message" &&
                replay.sessionId == sessionId &&
                replay.entryId == caption.id &&
                replay.revision?.toLong() == caption.revision &&
                replay.mediaId != null &&
                replay.status in setOf("available", "partial")

        fun resultEntry(
            response: JSONObject,
            sessionId: String,
            epoch: Int,
            generation: Int,
            caption: VoiceCaption,
        ): JSONObject? {
            val session = response.getJSONObject("session")

            check(
                session.getString("sessionId") == sessionId &&
                    session.getInt("epoch") == epoch &&
                    session.getInt("generation") == generation &&
                    session.getString("status") == "active",
            ) { "Result interval snapshot owner changed" }
            val entries = response.getJSONArray("entries")

            return (0 until entries.length()).map { entries.getJSONObject(it) }.singleOrNull {
                it.getString("id") == caption.id &&
                    it.getInt("epoch") == caption.epoch &&
                    it.getLong("revision") == caption.revision &&
                    it.getString("text") == caption.text &&
                    it.opt("startMs") is Number &&
                    it.opt("endMs") is Number
            }
        }

        fun freshText(
            current: VoiceCaption,
            baseline: VoiceCaption?,
        ): String =
            when {
                baseline == null -> current.text
                current.revision <= baseline.revision -> ""
                current.text.startsWith(baseline.text) -> current.text.removePrefix(baseline.text)
                else -> "" // A rewrite cannot turn old permission text into fresh result evidence.
            }
    }
}
