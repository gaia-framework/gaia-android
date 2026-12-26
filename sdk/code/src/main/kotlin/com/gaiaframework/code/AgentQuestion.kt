package com.gaiaframework.code

import kotlinx.serialization.Serializable

@Serializable
data class AgentQuestion(
    val id: String,
    val text: String,
    val options: List<String> = emptyList(),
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
}

fun validReply(text: String) = text.trim().length in 1..4000

fun validSessionTitle(title: String) = title.trim().length in 1..120 && title.none { it.isISOControl() || it == '\u2028' || it == '\u2029' }
