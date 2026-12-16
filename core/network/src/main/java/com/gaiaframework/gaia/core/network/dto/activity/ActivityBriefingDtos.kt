package com.gaiaframework.gaia.core.network.dto.activity

import kotlinx.serialization.Serializable

@Serializable
data class ActivityBriefingDto(
    val revision: Long,
    val asOf: String,
    val since: String? = null,
    val partial: List<String>,
    val total: Int,
    val items: List<BriefingItemDto>,
    val alerts: String,
    val learning: Boolean,
    val goals: List<ObjectiveDto>,
    val routines: List<RoutineDto>,
    val lessons: List<LessonDto>,
    val suggestions: List<SuggestionDto>,
    val plan: GuidedPlanDto? = null,
    val proposalId: String? = null,
)

@Serializable
data class BriefingItemDto(
    val id: String,
    val source: String,
    val sourceId: String,
    val title: String,
    val detail: String,
    val status: String,
    val updatedAt: String,
    val reason: String,
    val needsYou: Boolean,
    val conversationId: String? = null,
)

@Serializable
data class ObjectiveDto(
    val id: String,
    val title: String,
    val milestones: List<String>,
    val completed: Int,
    val targetAt: String? = null,
    val status: String,
    val assignmentIds: List<String>,
    val next: String? = null,
)

@Serializable
class RoutineDto(
    val id: String,
    val title: String,
    val steps: List<String>,
    val uses: Int,
)

@Serializable
class LessonDto(
    val id: String,
    val title: String,
    val detail: String,
    val assignmentId: String,
    val createdAt: String,
)

@Serializable
class SuggestionDto(
    val title: String,
    val detail: String,
    val assignmentId: String,
)

@Serializable
data class GuidedPlanDto(
    val id: String,
    val title: String,
    val steps: List<String>,
    val explanation: List<String>,
    val preserved: List<String>,
    val removed: List<String>,
    val permission: String,
    val goalId: String? = null,
    val sourceId: String? = null,
    val revision: Long? = null,
    val changeLimit: Int? = null,
)

@Serializable
data class BriefingChangeDto(
    val action: String,
    val revision: Long,
    val projectId: String? = null,
    val assistantId: String? = null,
    val asOf: String? = null,
    val alerts: String? = null,
    val learning: Boolean? = null,
    val objective: String? = null,
    val title: String? = null,
    val milestones: List<String>? = null,
    val targetAt: String? = null,
    val goalId: String? = null,
    val routineId: String? = null,
    val lessonId: String? = null,
    val planId: String? = null,
    val assignmentId: String? = null,
    val assignmentRevision: Long? = null,
    val steps: List<String>? = null,
) {
    override fun toString() = "BriefingChangeDto(redacted)"
}
