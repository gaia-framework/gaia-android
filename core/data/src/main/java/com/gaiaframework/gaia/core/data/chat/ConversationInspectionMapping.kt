package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.ConversationInspection
import com.gaiaframework.gaia.core.model.InspectionTurn
import com.gaiaframework.gaia.core.model.ModelActivity
import com.gaiaframework.gaia.core.model.RunVersions
import com.gaiaframework.gaia.core.network.dto.ConversationInspectionDto
import com.gaiaframework.gaia.core.network.dto.InspectionTurnDto
import com.gaiaframework.gaia.core.network.dto.RunVersionsDto

internal fun ConversationInspectionDto.toInspectionModel(): ConversationInspection =
    ConversationInspection(
        conversationId = conversationId,
        turns = turns.map { it.toInspectionModel() },
        usage = usage.toInspectionModel(),
        childUsage = childUsage.toInspectionModel(),
        models = models.map { ModelActivity(it.usage.toInspectionModel(), it.model) },
        toolCalls = toolCalls,
        childRuns = childRuns,
        modelSwitches = modelSwitches,
        partial = partial,
        nextBefore = nextBefore?.takeIf(String::isNotBlank),
    )

private fun InspectionTurnDto.toInspectionModel(): InspectionTurn =
    InspectionTurn(
        runId = runId,
        status = status,
        createdAt = createdAt,
        toolCalls = toolCalls,
        childRuns = childRuns,
        usage = usage.toInspectionModel(),
        completedAt = completedAt,
        model = model,
        historyMessages = historyMessages,
        inputContextTokens = inputContextTokens,
        versions = versions?.toInspectionModel(),
        team = team?.toInspectionModel(),
    )

internal fun RunVersionsDto.toInspectionModel() = RunVersions(instructions, tools, settings, agent, release)
