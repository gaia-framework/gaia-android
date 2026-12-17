package com.gaiaframework.gaia.core.model.insights

data class InsightSituation(
    val id: String,
    val title: String,
    val summary: String,
    val updatedAt: String,
    val links: List<SituationLink>,
    val history: List<SituationEvent>,
    val plan: String? = null,
    val investigation: String? = null,
    val outlook: GoalOutlook? = null,
)

data class SituationLink(
    val itemId: String,
    val title: String,
    val reason: String,
    val relationship: SituationRelationship,
    val itemRevision: Long? = null,
    val relation: GoalRelation? = null,
    val needsReview: Boolean = false,
)

enum class GoalRelation(
    val wire: String,
) {
    RelatesTo("relatesTo"),
    DependsOn("dependsOn"),
    Blocks("blocks"),
    Supports("supports"),
    Verifies("verifies"),
    Supersedes("supersedes"),
    Fulfills("fulfills"),
}

enum class LinkDecision {
    Confirm,
    Exclude,
    Restore,
}

enum class SituationRelationship(
    vararg choices: LinkDecision,
) {
    Verified(LinkDecision.Exclude),
    Confirmed(LinkDecision.Exclude),
    Suggested(LinkDecision.Confirm, LinkDecision.Exclude),
    Excluded(LinkDecision.Restore),
    Available(LinkDecision.Confirm),
    ;

    val decisions = choices.toSet()
    val inManagement get() = this == Excluded || this == Available
}

data class SituationEvent(
    val at: String,
    val detail: String,
)

val dailyInvestigationRange = 0..12
