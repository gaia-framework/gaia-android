package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.NewAssistant
import com.gaiaframework.gaia.core.model.PresentationTool
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.dto.AssistantDto
import com.gaiaframework.gaia.core.network.dto.AssistantToolDto
import com.gaiaframework.gaia.core.network.dto.CreateAssistantDto
import com.gaiaframework.gaia.core.network.dto.DelegationDto
import com.gaiaframework.gaia.core.network.dto.UpdateDelegationDto
import com.gaiaframework.gaia.core.network.dto.delegationDto
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkAssistantRepository
    @Inject
    constructor(
        private val api: AssistantApi,
    ) : AssistantRepository {
        override suspend fun assistants(): List<Assistant> = api.assistants().assistants.map(::mapAssistant)

        override suspend fun assistant(id: String): Assistant = mapAssistant(api.assistant(id).assistant)

        override suspend fun create(request: NewAssistant): Assistant =
            mapAssistant(
                api.createAssistant(
                    CreateAssistantDto(
                        name = request.name,
                        description = request.description,
                        model = request.model,
                        instructions = request.instructions,
                        voiceDelegationMode = request.voiceDelegationMode,
                        tools = request.tools.filterNot(PresentationTool::reserved).map(::AssistantToolDto),
                        delegation = delegationDto(request.delegationEnabled, request.agentTeam),
                    ),
                ),
            )

        override suspend fun delete(id: String) = api.deleteAssistant(id)

        override suspend fun updateDelegation(
            id: String,
            enabled: Boolean,
        ): Assistant = mapAssistant(api.updateDelegation(id, UpdateDelegationDto(DelegationDto(enabled))))

        override suspend fun updateTeam(
            id: String,
            choice: TeamChoice,
        ): Assistant = mapAssistant(api.updateDelegation(id, UpdateDelegationDto(delegationDto(true, choice))))

        private fun mapAssistant(value: AssistantDto): Assistant =
            Assistant(
                id = value.id,
                name = value.name,
                description = value.description,
                model = value.model,
                instructions = value.instructions,
                voiceDelegationMode = value.voiceDelegationMode,
                tools = value.tools?.map(AssistantToolDto::name)?.filterNot(PresentationTool::reserved),
                delegationEnabled = value.delegation?.enabled == true,
                agentTeam = value.delegation?.teamChoice(),
            )
    }
