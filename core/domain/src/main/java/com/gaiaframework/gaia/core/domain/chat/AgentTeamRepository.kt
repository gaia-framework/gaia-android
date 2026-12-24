package com.gaiaframework.gaia.core.domain.chat

import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamEvents
import com.gaiaframework.gaia.core.model.AgentTeamFinding
import com.gaiaframework.gaia.core.model.AgentTeamInput
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTask
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec

interface AgentTeamRepository {
    suspend fun catalog(): AgentTeamCatalog

    suspend fun board(root: String): AgentTeam

    suspend fun events(
        root: String,
        after: Long,
    ): AgentTeamEvents

    suspend fun submit(
        root: String,
        change: TeamChange,
        key: String,
    )

    suspend fun save(
        preset: AgentTeamPreset,
        key: String,
    ): AgentTeamPreset

    suspend fun delete(
        preset: AgentTeamPreset,
        key: String,
    )
}

sealed interface TeamChange {
    data class Start(
        val objective: String,
        val role: AgentTeamRole,
        val task: AgentTeamTaskSpec,
        val strategy: String? = null,
    ) : TeamChange

    data class Strategy(
        val revision: Long,
        val strategy: String,
    ) : TeamChange

    data class Assign(
        val task: AgentTeamTask,
        val role: AgentTeamRole,
        val inputs: List<AgentTeamInput>,
    ) : TeamChange

    data class Review(
        val task: AgentTeamTask,
        val decision: String,
        val reason: String,
        val findings: List<AgentTeamFinding>,
        val instructions: String? = null,
    ) : TeamChange

    data class FollowUp(
        val revision: Long,
        val task: AgentTeamTaskSpec,
        val freshRole: AgentTeamRole? = null,
    ) : TeamChange
}
