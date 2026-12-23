package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.network.AgentTeamsClient
import com.gaiaframework.gaia.core.network.dto.TeamAssignmentDto
import com.gaiaframework.gaia.core.network.dto.TeamDecisionDto
import com.gaiaframework.gaia.core.network.dto.TeamEditDto
import com.gaiaframework.gaia.core.network.dto.TeamPlanDto
import com.gaiaframework.gaia.core.network.dto.TeamPresetDto
import com.gaiaframework.gaia.core.network.mappedApiCall
import javax.inject.Inject

class NetworkAgentTeamRepository
    @Inject
    constructor(
        private val client: AgentTeamsClient,
    ) : AgentTeamRepository {
        override suspend fun catalog() = mappedApiCall { client.catalog() }

        override suspend fun board(root: String) = mappedApiCall { client.board(root).also { check(it.rootRunId == root) } }

        override suspend fun events(
            root: String,
            after: Long,
        ) = mappedApiCall { client.events(root, after) }

        override suspend fun submit(
            root: String,
            change: TeamChange,
            key: String,
        ) {
            mappedApiCall {
                when (change) {
                    is TeamChange.Start ->
                        client.plan(
                            root,
                            key,
                            TeamPlanDto(
                                change.objective,
                                listOf(change.role),
                                listOf(change.task),
                                change.strategy,
                            ),
                        )
                    is TeamChange.Strategy -> client.edit(root, key, TeamEditDto(change.revision, strategy = change.strategy))
                    is TeamChange.FollowUp ->
                        client.edit(
                            root,
                            key,
                            TeamEditDto(change.revision, roles = change.freshRole?.let { listOf(it) }, tasks = listOf(change.task)),
                        )
                    is TeamChange.Assign ->
                        client.assign(
                            root,
                            change.task.key,
                            key,
                            TeamAssignmentDto(change.task.revision, change.role.bindingRevision, change.inputs),
                        )
                    is TeamChange.Review -> {
                        val last = change.task.attempts.maxByOrNull { it.attempt }
                        val request =
                            TeamDecisionDto(
                                change.task.revision,
                                change.decision,
                                change.reason,
                                last?.attempt,
                                last?.childRunId,
                                change.findings,
                                change.instructions.takeIf { change.decision == "revise" },
                            )
                        client.decide(root, change.task.key, key, request)
                    }
                }
                Unit
            }
        }

        override suspend fun save(
            preset: AgentTeamPreset,
            key: String,
        ) = mappedApiCall {
            val roles = preset.roles.map { it.copy(subagentId = null, bindingRevision = 1) }
            val dto =
                TeamPresetDto(
                    preset.name,
                    roles,
                    preset.revision.takeIf { preset.id.isNotEmpty() },
                    preset.strategy,
                    preset.strictRoles,
                    preset.tasks,
                    preset.objective,
                    preset.projectId,
                    shareKnowledge = preset.projectId != null && preset.shareKnowledge,
                )
            if (preset.id.isEmpty()) client.createPreset(key, dto) else client.updatePreset(preset.id, key, dto)
        }

        override suspend fun delete(
            preset: AgentTeamPreset,
            key: String,
        ) = mappedApiCall {
            client.deletePreset(preset.id, key, preset.revision)
        }
    }
