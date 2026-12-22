package com.gaiaframework.gaia.core.domain.chat

import com.gaiaframework.gaia.core.model.ConversationInspection
import com.gaiaframework.gaia.core.model.ExperienceCoverage
import com.gaiaframework.gaia.core.model.ExperienceSample
import com.gaiaframework.gaia.core.model.InspectionConfiguration
import com.gaiaframework.gaia.core.model.RunFeedback
import com.gaiaframework.gaia.core.model.RunInspection
import kotlinx.coroutines.flow.Flow

interface RunInspectionRepository {
    val sessions: Flow<Long?>

    fun isCurrent(owner: Long): Boolean

    suspend fun configuration(owner: Long): InspectionConfiguration

    suspend fun inspectConversation(
        owner: Long,
        conversationId: String,
        before: String?,
    ): ConversationInspection

    suspend fun inspect(
        owner: Long,
        runId: String,
    ): RunInspection

    suspend fun sample(
        owner: Long,
        runId: String,
    ): String

    suspend fun feedback(
        owner: Long,
        runId: String,
        value: RunFeedback,
    )

    suspend fun experience(
        owner: Long,
        samples: List<ExperienceSample>,
        coverage: List<ExperienceCoverage>,
    )
}
