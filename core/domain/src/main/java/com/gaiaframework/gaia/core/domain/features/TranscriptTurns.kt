package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.LiveTranscriptEvent
import com.gaiaframework.gaia.core.model.TranscriptSegment
import com.gaiaframework.gaia.core.model.TranscriptionResult

/** Session-local projection; finalized turns cannot be replaced by late provisional text. */
class TranscriptTurns {
    private data class Turn(
        val event: LiveTranscriptEvent,
        val final: Boolean,
    )

    private val turns = linkedMapOf<String, Turn>()
    private var session: String? = null
    private var sequence = -1L

    fun accept(event: LiveTranscriptEvent): Boolean {
        if (session != null && session != event.sessionId) return false
        if (event.sequence <= sequence) return false
        session = event.sessionId
        sequence = event.sequence
        val id = event.itemId
        if (id != null && event.type in TURN_EVENTS) updateTurn(id, event)
        return true
    }

    private fun updateTurn(
        id: String,
        event: LiveTranscriptEvent,
    ) {
        val previous = turns[id]
        if (previous?.final == true) return
        check(turns.size < MAX_TURNS || previous != null) { "The transcript reached its turn limit." }
        val merged =
            event.copy(
                text = event.text ?: previous?.event?.text,
                previousItemId = event.previousItemId ?: previous?.event?.previousItemId,
            )
        turns[id] = Turn(merged, event.type == "transcription.final")
        check(
            turns.values.sumOf {
                it.event.text
                    .orEmpty()
                    .length
            } <= MAX_TEXT,
        ) { "The transcript reached its text limit." }
    }

    fun result(): TranscriptionResult {
        val ordered = orderedTurns()
        return TranscriptionResult(
            text = ordered.joinToString("\n") { it.event.text.orEmpty() }.trim(),
            segments =
                ordered.filter { it.final }.map { turn ->
                    val item = turn.event
                    TranscriptSegment(item.itemId.orEmpty(), item.text.orEmpty(), item.speaker, item.startSeconds, item.endSeconds)
                },
            languages = ordered.flatMap { it.event.languages }.distinct(),
        )
    }

    val provisionalText: String get() = orderedTurns().filterNot { it.final }.joinToString("\n") { it.event.text.orEmpty() }.trim()

    val provisional: Boolean get() = turns.values.any { !it.final && !it.event.text.isNullOrEmpty() }

    private fun orderedTurns(): List<Turn> {
        val result = mutableListOf<Turn>()
        val visited = mutableSetOf<String>()

        fun append(id: String) {
            if (!visited.add(id)) return
            val turn = turns[id] ?: return
            turn.event.previousItemId
                ?.takeIf { it in turns }
                ?.let(::append)
            result += turn
        }
        turns.keys.forEach(::append)
        return result
    }

    private companion object {
        val TURN_EVENTS = setOf("transcription.partial", "transcription.final", "transcription.committed")
        const val MAX_TURNS = 4_096
        const val MAX_TEXT = 1_048_576
    }
}
