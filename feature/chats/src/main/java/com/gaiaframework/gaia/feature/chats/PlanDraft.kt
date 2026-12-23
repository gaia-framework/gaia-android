package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec
import java.util.UUID

internal data class PlanDraft(
    val objective: String = "",
    val role: String = "",
    val instructions: String = "",
    val criteria: String = "",
    val messages: Boolean = false,
) {
    val complete get() = objective.isNotBlank() && validSubagentName(role) && instructions.isNotBlank() && criteria.isNotBlank()

    fun start(messaging: Boolean): TeamChange.Start {
        val worker = AgentTeamRole("manual_" + UUID.randomUUID(), role.trim())
        val first = AgentTeamTaskSpec("T1", worker.key, instructions.trim(), criteria.trim(), emptyList(), messaging && messages)
        return TeamChange.Start(objective.trim(), worker, first)
    }
}
