package com.gaiaframework.gaia.core.ui.voice

import com.gaiaframework.gaia.core.model.VoiceSessionState

internal data class VoiceCaptionRow(
    val id: String,
    val speaker: String,
    val text: String,
    val imageCount: Int = 0,
    val partial: Boolean = false,
)

/** Insert saved typed input at its observed position without inventing transcript indices or revisions. */
internal fun voiceCaptionRows(session: VoiceSessionState): List<VoiceCaptionRow> =
    buildList {
        val captions = session.captions.map { it.id }.toSet()
        val inputs = session.typedInputs.groupBy { it.afterCaptionId?.takeIf(captions::contains) }

        fun appendInput(anchor: String?) {
            inputs[anchor].orEmpty().forEach {
                add(VoiceCaptionRow("typed:${it.messageId}", "user", it.text, it.imageMediaIds.size))
            }
        }
        appendInput(null)
        session.captions.forEach {
            add(VoiceCaptionRow("caption:${it.id}", it.speaker, it.text, partial = it.partial))
            appendInput(it.id)
        }
        session.captionPreviews.forEach {
            add(VoiceCaptionRow("preview:${it.speaker}:${it.id}", it.speaker, it.text, partial = true))
        }
    }
