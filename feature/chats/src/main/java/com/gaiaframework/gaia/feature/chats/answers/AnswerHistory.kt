package com.gaiaframework.gaia.feature.chats.answers

import com.gaiaframework.gaia.core.model.AnswerKey
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.PresentationTool

internal data class Part(
    val invocation: String,
    val document: Document,
    val key: AnswerKey?,
)

internal data class Surface(
    val parts: List<Part>,
    val previous: List<Part> = emptyList(),
) {
    val title = parts.first().document.title

    fun accepts(next: Part): Boolean {
        val docs = parts.map { it.document } + next.document
        if (next.document.revises || title != next.document.title) return false
        if (docs.any { it.legacy || !it.independent }) return false
        val nodes = docs.flatMap { it.nodes }
        return nodes.size <= 48 &&
            nodes.distinctBy { it.id }.size == nodes.size &&
            docs.sumOf { it.count } <= 130 &&
            docs.sumOf { it.bytes } <= 24 * 1024
    }
}

internal sealed interface AnswerSlot {
    data class Ready(
        val surface: Surface,
    ) : AnswerSlot

    data object Unavailable : AnswerSlot

    data object Overflow : AnswerSlot

    data object Joined : AnswerSlot
}

private class Budget {
    private var nodes = 0
    private var items = 0
    private var bytes = 0

    fun admit(document: Document): Boolean {
        nodes += document.nodes.size
        items += document.count
        bytes += document.bytes
        return nodes <= 64 && items <= 160 && bytes <= 32 * 1024
    }
}

private fun String?.validId() = !isNullOrBlank() && this != "." && this != ".."

@Suppress("CyclomaticComplexMethod") // Admission and grouping share one pass over the original message order.
internal fun ConversationMessage.answerSlots(conversation: String?, previous: List<Part> = emptyList()): Map<Int, AnswerSlot> {
    val wrongConversation = conversationId != null && conversationId != conversation
    if (role != "assistant" || voice != null || wrongConversation) return emptyMap()
    val slots = mutableMapOf<Int, AnswerSlot>()
    val seen = mutableSetOf<String>()
    val budget = Budget()
    var completed = 0
    var anchor = -1
    var last = -2
    var linked = false
    content.forEachIndexed { index, item ->
        if (!PresentationTool.completed(item)) return@forEachIndexed
        if (++completed > 4) {
            slots[index] = AnswerSlot.Overflow
            return slots
        }
        val doc = item.parseDocument()
        val invocation = item.toolInvocationId?.takeIf { it.validId() }
        if (doc == null || invocation == null || !seen.add(invocation)) {
            slots[index] = AnswerSlot.Unavailable
        } else if (!budget.admit(doc)) {
            slots[index] = AnswerSlot.Overflow
            return slots
        } else {
            val saved = conversation != null && conversation.validId() && id.validId() && !id.startsWith("run:")
            val part = Part(invocation, doc, if (saved) AnswerKey(requireNotNull(conversation), id, invocation) else null)
            val group = (slots[anchor] as? AnswerSlot.Ready)?.surface
            if (last == index - 1 && group?.accepts(part) == true) {
                slots[anchor] = AnswerSlot.Ready(group.copy(parts = group.parts + part))
                slots[index] = AnswerSlot.Joined
            } else {
                val before = if (doc.revises && !linked) previous else emptyList()
                if (before.isNotEmpty()) linked = true
                anchor = index
                slots[index] = AnswerSlot.Ready(Surface(listOf(part), before))
            }
            last = index
        }
    }
    return slots
}
