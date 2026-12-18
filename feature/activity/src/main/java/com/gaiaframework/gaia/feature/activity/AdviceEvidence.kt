package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityIssue
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing

/** Recheck the advice and destination before showing an assignment inside the draft editor. */
internal suspend fun ActivityRepository.loadEvidence(
    briefing: ActivityBriefing,
    review: AdviceReview,
    id: String?,
): AdviceReview {
    if (id == null) return review
    val unavailable = review.copy(evidenceUnavailable = true)
    if (review.result?.examples?.any { it.assignmentId == id } != true || !id.matches(Regex("[A-Za-z0-9_-]{1,160}"))) {
        return unavailable
    }
    val example =
        try {
            assignment(id)
        } catch (failure: ActivityFailure) {
            if (failure.issue != ActivityIssue.Unavailable) throw failure
            return unavailable
        }
    return if (example.item.scope == briefing.scope && example.item.sourceId == id) review.copy(example = example) else unavailable
}
