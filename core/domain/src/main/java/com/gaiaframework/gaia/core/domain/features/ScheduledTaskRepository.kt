package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.ScheduledTask
import com.gaiaframework.gaia.core.model.ScheduledTaskDraft
import com.gaiaframework.gaia.core.model.ScheduledTaskExecution

interface ScheduledTaskRepository {
    suspend fun tasks(): List<ScheduledTask>

    suspend fun save(
        original: ScheduledTask?,
        draft: ScheduledTaskDraft,
    ): ScheduledTask

    suspend fun pause(id: String)

    suspend fun resume(id: String): ScheduledTask

    suspend fun cancel(id: String)

    suspend fun delete(id: String)

    suspend fun executions(id: String): List<ScheduledTaskExecution>
}
