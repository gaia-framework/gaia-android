package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.realtime.live.LivePlaybackPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

private const val PLAYBACK_TIMEOUT_MS = 32_000L
private const val RECHECK_MS = 15L

/** One connection's output only. No text, commands, audio or approvals are retained for resumption. */
internal class RealtimePlayout(
    private val scope: CoroutineScope,
    private val position: () -> LivePlaybackPosition,
    private val clear: () -> Unit,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var response: String? = null
    private var interrupted = false
    private var awaitingResponse = false
    private var target: Long? = null
    private var pending: Receipt? = null
    private var wait: Job? = null
    private val retired = linkedSetOf<String>()
    private val seen = linkedSetOf<String>()

    @Synchronized fun reset() {
        wait?.cancel()
        pending = null
        target = null
        seen.clear()
        retired.clear()
        awaitingResponse = false
        interrupted = false
        response = null
    }

    @Synchronized fun interrupt() {
        interrupted = true
        response?.let {
            retired.remember(it)
            awaitingResponse = true
        }
        response = null
        target = null
        finish(false)
        clear()
    }

    @Synchronized fun admit(event: JsonObject): Boolean {
        val nested = event["response"] as? JsonObject
        val id = event.responseId()?.takeIf { it.isNotBlank() }
        return when (event.field("type")) {
            "input_audio_buffer.speech_started" -> {
                interrupt()
                false
            }
            "response.done" -> {
                if (nested?.field("status") in setOf("cancelled", "failed")) cancelResponse(id)
                false
            }
            "response.created" -> acceptResponse(id, created = true)
            "response.output_audio.delta", "response.output_audio_transcript.delta", "session.output_audio.delta" -> acceptResponse(id)
            else -> true
        }
    }

    private fun cancelResponse(id: String?) {
        if (id == null || id == response) interrupt() else retired.remember(id)
    }

    // ID-bearing turns can leave trailing untagged audio after an interruption.
    // Providers that never identify their responses still need to start the next turn.
    @Synchronized fun acceptsAnonymousAudio() = !awaitingResponse

    private fun acceptResponse(
        id: String?,
        created: Boolean = false,
    ): Boolean {
        if (id == null && !created) return acceptsAnonymousAudio()
        if (id in retired) return false
        if (response != id || id == null) {
            response?.let { retired.remember(it) }
            finish(false)
            response = id
            awaitingResponse = false
            interrupted = false
            // The device may still be playing the previous response when a tool-only turn starts.
            // Keep its sample target until playback drains or an interruption clears it.
        }
        return true
    }

    @Synchronized fun audio(admit: () -> Boolean): Boolean {
        val accepted = admit()
        if (accepted) {
            val audio = position()
            interrupted = false
            target = audio.playedSamples + audio.queuedSamples
        } else {
            interrupt()
        }
        return accepted
    }

    private fun JsonObject.responseId() = field("response_id") ?: field("responseId") ?: (this["response"] as? JsonObject)?.field("id")

    private fun belongsToAnotherTurn(owner: String?) = owner != null && (owner in retired || (response != null && owner != response))

    @Synchronized fun await(
        event: JsonObject,
        send: (String) -> Unit,
    ) {
        val id = event.field("continuationId")?.takeIf { it.isNotBlank() } ?: return
        if (id in seen) return
        seen.remember(id)
        val owner = event.field("responseId")
        val canCancel = (event["playbackCancellation"] as? JsonPrimitive)?.booleanOrNull == true
        val receipt = Receipt(id, canCancel, send, nowMs() + PLAYBACK_TIMEOUT_MS)
        val mismatched = belongsToAnotherTurn(owner)
        if (target == null || mismatched) {
            // Tool-only responses can legitimately have no audio. A cleared queue is not a silent turn.
            receipt.report(!mismatched && !interrupted && position().queuedSamples == 0L)
            return
        }
        finish(false)
        pending = receipt
        wait =
            scope.launch {
                do {
                    delay(RECHECK_MS)
                } while (checkProgress(receipt))
            }
    }

    @Synchronized private fun checkProgress(receipt: Receipt): Boolean {
        if (pending !== receipt) return false
        val playback = position()
        when {
            nowMs() >= receipt.deadline -> interrupt()
            playback.queuedSamples == 0L -> {
                val expected = target ?: return false
                finish(expected > 0 && playback.playedSamples >= expected)
                target = null
            }
        }
        return pending === receipt
    }

    private fun finish(completed: Boolean) {
        val receipt = pending ?: return
        wait?.cancel()
        wait = null
        pending = null
        receipt.report(completed)
    }

    private fun Receipt.report(completed: Boolean) {
        if (completed || canCancel) {
            send(
                buildJsonObject {
                    val outcome = if (completed) "playback_completed" else "playback_cancelled"
                    put("type", "realtime.response.continuation." + outcome)
                    put("continuationId", id)
                }.toString(),
            )
        }
    }

    private class Receipt(
        val id: String,
        val canCancel: Boolean,
        val send: (String) -> Unit,
        val deadline: Long,
    )
}

private fun MutableSet<String>.remember(id: String) {
    add(id)
    if (size > 128) remove(first())
}

private fun JsonObject.field(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull
