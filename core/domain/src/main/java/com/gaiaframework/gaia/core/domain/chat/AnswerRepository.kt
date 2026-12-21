package com.gaiaframework.gaia.core.domain.chat

import com.gaiaframework.gaia.core.model.AnswerKey
import com.gaiaframework.gaia.core.model.AnswerSelections
import com.gaiaframework.gaia.core.model.PendingReviews

interface AnswerRepository {
    suspend fun load(key: AnswerKey): AnswerSelections

    /** A stale revision returns null. Never automatically retry with a newer revision. */
    suspend fun save(
        key: AnswerKey,
        selections: AnswerSelections,
    ): AnswerSelections?

    suspend fun approvals(cursor: String?): PendingReviews
}
