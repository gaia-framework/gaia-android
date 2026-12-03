package com.gaiaframework.gaia

import android.os.SystemClock
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Exact fixture ACK/caption/software-playhead gate; not physical audibility or word-coverage proof. */
internal class NativeVoiceSubagentResultSpeechJourney(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeVoiceLiveFixture,
    private val bridge: String,
    private val expected: List<String>,
    private val deadline: NativeVoiceAcceptanceDeadline,
) : AutoCloseable {
    private val sessionId = checkNotNull(fixture.viewModel.sessionState.value.sessionId)

    private data class Initial(
        val epoch: Int,
        val generation: Int,
    )

    private val initial = rawSnapshot().getJSONObject("session").let { Initial(it.getInt("epoch"), it.getInt("generation")) }
    private val captions =
        fixture.viewModel.sessionState.value.captions
            .associateBy { it.id }
    private val captionGroupingPartial = mutableMapOf<String, Boolean>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val observation = start()

    fun await(parentRunId: String): JSONObject {
        compose.waitUntil(deadline.remaining(45_000)) { observation.isCompleted }
        return runBlocking { observation.await() }.also {
            check(it.getString("parentRunId") == parentRunId) { "Final-result accepted parent changed" }
            fixture.resultSpeechObservations.add(it)
        }
    }

    override fun close() = scope.cancel()

    private fun start(): Deferred<JSONObject> {
        var gate: NativeVoiceResultSpeechGate? = null
        val canonicalStability = NativeVoiceCanonicalStability()
        var playedBaseline = 0L
        return startObserver(scope) {
            deadline.remaining(1)
            val state = fixture.viewModel.sessionState.value
            check(state.sessionId == sessionId && state.connection == VoiceConnectionState.ACTIVE && !state.outputMuted) {
                "Final child-result call ended or changed before software playback qualified"
            }
            val parents = state.taskRunIds.distinct()
            check(parents.size <= 1) { "Expected one accepted arithmetic parent" }
            val parentRunId = parents.singleOrNull() ?: return@startObserver null
            val accepted = deliveryState(parentRunId)
            check(accepted != "uncertain") { "Final child-result delivery is uncertain" }
            if (accepted != "accepted") return@startObserver null
            var position = fixture.audio.lastPosition
            var activity = fixture.audio.resultActivity.snapshot()
            var generation = fixture.audio.resultGeneration.get()
            var clears = fixture.audio.playbackClears.get()
            if (gate == null) {
                playedBaseline = position.playedSamples
                gate =
                    NativeVoiceResultSpeechGate(
                        initial.epoch,
                        clears,
                        position.discardedSamples,
                        generation,
                        activity.voicedFrames,
                        SystemClock.elapsedRealtime(),
                    )
            }
            val matched = matchingCaptions(state.captions, captions, expected, initial.epoch)
            val identity = matched.takeIf { it.isNotEmpty() }?.joinToString { "${it.id}/${it.revision}/${it.text}" }
            val canonicalIdentity =
                if (playbackAdvanced(position.playedSamples, playedBaseline) && identity != null) canonicalTimingIdentity(matched) else null
            // HTTP can block while output/captions or the call change. Only post-I/O state may qualify the proof.
            val currentCall = fixture.viewModel.sessionState.value
            check(currentCall.sessionId == sessionId && currentCall.connection == VoiceConnectionState.ACTIVE && !currentCall.outputMuted) {
                "Final-result owner changed during canonical observation"
            }
            val freshMatched = matchingCaptions(currentCall.captions, captions, expected, initial.epoch)
            val freshIdentity = freshMatched.takeIf { it.isNotEmpty() }?.joinToString { "${it.id}/${it.revision}/${it.text}" }
            val proven = canonicalStability.observe(canonicalIdentity.takeIf { identity == freshIdentity }, SystemClock.elapsedRealtime())
            position = fixture.audio.lastPosition
            activity = fixture.audio.resultActivity.snapshot()
            generation = fixture.audio.resultGeneration.get()
            clears = fixture.audio.playbackClears.get()
            val quiet =
                checkNotNull(gate).observe(
                    NativeVoiceResultSpeechGate.Observation(
                        SystemClock.elapsedRealtime(),
                        true,
                        initial.epoch,
                        clears,
                        position.discardedSamples,
                        generation,
                        freshIdentity,
                        position.playedSamples,
                        position.queuedSamples,
                        activity,
                    ),
                )
            val playedAdvanced = playbackAdvanced(position.playedSamples, playedBaseline)
            if (quiet && playedAdvanced && proven) {
                JSONObject()
                    .put("scenario", "subagent-final-result-speech")
                    .put("parentRunId", parentRunId)
                    .put("epoch", initial.epoch)
                    .put("generation", initial.generation)
                    .put("providerResultAccepted", true)
                    .put("resultSpecificCaptionMatched", true)
                    .put("captionIds", JSONArray(matched.map { it.id }))
                    .put("captionGroupingPartial", JSONObject(captionGroupingPartial.toMap()))
                    .put("providerTurnFinalityQualified", false)
                    .put("playedSamplesBeforeReconnect", position.playedSamples)
                    .put("resultPlayedSamples", position.playedSamples - playedBaseline)
                    .put("queuedSamplesBeforeReconnect", position.queuedSamples)
                    .put("discardedSamples", position.discardedSamples)
                    .put("quietWindowMs", 2_000)
                    .put("softwarePlaybackDrain", true)
                    .put("physicalAudibilityQualified", false)
                    .put("fullWordCoverageQualified", false)
            } else {
                null
            }
        }
    }

    private fun deliveryState(parentRunId: String): String {
        val url =
            bridge
                .toHttpUrl()
                .newBuilder()
                .addPathSegment("result-delivery")
                .addQueryParameter("sessionId", sessionId)
                .addQueryParameter("runId", parentRunId)
                .addQueryParameter("epoch", initial.epoch.toString())
                .addQueryParameter("generation", initial.generation.toString())
                .build()
        return fixture.connection.bare
            .newCall(Request.Builder().url(url).build())
            .apply {
                timeout().timeout(deadline.remaining(5_000), TimeUnit.MILLISECONDS)
            }.execute()
            .use {
                check(it.isSuccessful) { "Owned final-result delivery observation rejected (${it.code})" }
                observedState(JSONObject(it.body.string()), initial.epoch).also { deadline.remaining(1) }
            }
    }

    private fun canonicalTimingIdentity(matched: List<VoiceCaption>): String? {
        val snapshot = rawSnapshot()
        val entries =
            matched.map { caption ->
                val entry = NativeVoiceResultSpeechJourney.resultEntry(snapshot, sessionId, initial.epoch, initial.generation, caption)
                if (!validTimedEntry(entry)) return null
                checkNotNull(entry).also { captionGroupingPartial[caption.id] = it.getBoolean("partial") }
            }
        return entries.joinToString { timedEntryIdentity(it) }
    }

    private fun rawSnapshot(): JSONObject {
        val url =
            fixture.connection.configuration.apiBaseUrl
                .trimEnd('/') + "/voice/sessions/$sessionId"
        return fixture.connection.client
            .newCall(Request.Builder().url(url).build())
            .apply {
                timeout().timeout(deadline.remaining(5_000), TimeUnit.MILLISECONDS)
            }.execute()
            .use {
                check(it.isSuccessful) { "Final-result timed caption is unavailable" }
                JSONObject(it.body.string()).also { deadline.remaining(1) }
            }
    }

    companion object {
        fun startObserver(
            scope: CoroutineScope,
            poll: suspend () -> JSONObject?,
        ): Deferred<JSONObject> =
            scope.async {
                while (true) {
                    poll()?.let { return@async it }
                    delay(100)
                }
                @Suppress("UNREACHABLE_CODE")
                error("Observer stopped")
            }

        fun timedEntryIdentity(entry: JSONObject): String =
            listOf("id", "revision", "text", "startMs", "endMs", "partial").joinToString { "$it=${entry.get(it)}" }

        fun validTimedEntry(entry: JSONObject?): Boolean =
            entry != null &&
                entry.opt("partial") is Boolean &&
                NativeVoiceResultIntervalCoverage.validTimes(entry.getDouble("startMs"), entry.getDouble("endMs"))

        fun playbackAdvanced(
            played: Long,
            baseline: Long,
        ): Boolean = played > 0 && played > baseline

        fun observedState(
            value: JSONObject,
            epoch: Int,
        ): String {
            check(value.getInt("epoch") == epoch) { "Final-result delivery epoch changed" }
            return value.getString("state").also { check(it in setOf("pending", "sent", "accepted", "uncertain")) }
        }

        fun matchingCaptions(
            current: List<VoiceCaption>,
            baseline: Map<String, VoiceCaption>,
            expected: List<String>,
            epoch: Int,
        ): List<VoiceCaption> {
            val fresh =
                current
                    .filter { it.speaker == "assistant" && it.epoch == epoch }
                    .map { it to NativeVoiceResultSpeechJourney.freshText(it, baseline[it.id]) }
                    .filter { (_, text) -> text.isNotBlank() }
            if (expected.isEmpty() ||
                expected.any { result -> fresh.none { (_, text) -> NativeVoiceResultCaptionMatcher.matches(text, result) } }
            ) {
                return emptyList()
            }
            return fresh.filter { (_, text) -> expected.any { NativeVoiceResultCaptionMatcher.matches(text, it) } }.map { it.first }
        }
    }
}

internal class NativeVoiceCanonicalStability {
    private var identity: String? = null
    private var since = 0L

    fun observe(
        incoming: String?,
        observedAtMs: Long,
    ): Boolean {
        if (incoming != identity) {
            identity = incoming
            since = observedAtMs
        }
        return identity != null && observedAtMs - since >= 2_000
    }
}
