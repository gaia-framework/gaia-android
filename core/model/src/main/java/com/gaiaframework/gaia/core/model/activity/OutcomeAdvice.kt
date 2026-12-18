package com.gaiaframework.gaia.core.model.activity

sealed interface AdviceSource {
    data class Assignment(
        val id: String,
    ) : AdviceSource

    data class Routine(
        val id: String,
    ) : AdviceSource

    data class Draft(
        val steps: List<String>,
    ) : AdviceSource
}

data class OutcomeAdvice(
    val id: String,
    val title: String,
    val detail: String,
    val examples: List<AdviceExample>,
    val check: String?,
)

data class AdviceExample(
    val assignmentId: String,
    val title: String,
)
