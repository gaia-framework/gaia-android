package com.gaiaframework.code

import kotlinx.serialization.Serializable

@Serializable
data class AgentQuestion(
    val id: String,
    val text: String,
    val options: List<String> = emptyList(),
    val items: List<QuestionItem>? = null,
) {
    val validGroup: Boolean
        get() =
            items != null &&
                items.size in 2..5 &&
                items.all { it.id.isNotBlank() && it.text.isNotBlank() } &&
                items.all { it.draft == null || (!it.skipped && validReply(it.draft)) } &&
                items.distinctBy { it.id }.size == items.size
}

@Serializable
data class QuestionItem(
    val id: String,
    val text: String,
    val options: List<String> = emptyList(),
    val draft: String? = null,
    val skipped: Boolean = false,
)

@Serializable
data class Clarification(
    val question: String,
    val answer: String? = null,
)

@Serializable
data class ContextCompaction(
    val state: String,
    val at: String,
)

sealed interface QuestionResponse {
    class Reply(
        answer: String,
    ) : QuestionResponse {
        val text = answer.trim()

        init {
            require(validReply(text))
        }
    }

    data object Skip : QuestionResponse

    /** A missing entry is never treated as a skip. The server receives the complete ordered set. */
    class Group(
        answers: List<ItemAnswer>,
    ) : QuestionResponse {
        val answers = answers.toList()
    }
}

class ItemAnswer private constructor(
    val id: String,
    val answer: String?,
) {
    companion object {
        fun reply(
            id: String,
            text: String,
        ) = ItemAnswer(id, QuestionResponse.Reply(text).text)

        fun skip(id: String) = ItemAnswer(id, null)
    }
}

fun validReply(text: String) = text.trim().length in 1..4000

fun validSessionTitle(title: String) = title.trim().length in 1..120 && title.none { it.isISOControl() || it == '\u2028' || it == '\u2029' }
