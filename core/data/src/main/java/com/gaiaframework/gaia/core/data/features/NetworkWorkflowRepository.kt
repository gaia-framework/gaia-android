package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.WorkflowExecutions
import com.gaiaframework.gaia.core.domain.features.WorkflowRepository
import com.gaiaframework.gaia.core.model.WorkflowApproval
import com.gaiaframework.gaia.core.model.WorkflowBinding
import com.gaiaframework.gaia.core.model.WorkflowBindingOrigin
import com.gaiaframework.gaia.core.model.WorkflowCapabilities
import com.gaiaframework.gaia.core.model.WorkflowEvent
import com.gaiaframework.gaia.core.model.WorkflowEventPage
import com.gaiaframework.gaia.core.model.WorkflowExecution
import com.gaiaframework.gaia.core.model.WorkflowFunction
import com.gaiaframework.gaia.core.model.WorkflowPage
import com.gaiaframework.gaia.core.model.WorkflowRecord
import com.gaiaframework.gaia.core.model.WorkflowSnapshot
import com.gaiaframework.gaia.core.model.WorkflowStatusFilter
import com.gaiaframework.gaia.core.model.WorkflowStep
import com.gaiaframework.gaia.core.network.WorkflowApi
import com.gaiaframework.gaia.core.network.WorkflowApprovalDto
import com.gaiaframework.gaia.core.network.WorkflowBindingDto
import com.gaiaframework.gaia.core.network.WorkflowEventDto
import com.gaiaframework.gaia.core.network.WorkflowExecutionDto
import com.gaiaframework.gaia.core.network.WorkflowRecordDto
import com.gaiaframework.gaia.core.network.WorkflowStepDto
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject

private fun etag(revision: Int) = "\"$revision\""

class NetworkWorkflowRepository
    @Inject
    constructor(
        private val api: WorkflowApi,
    ) : WorkflowRepository,
        WorkflowExecutions by NetworkWorkflowExecutions(api) {
        override suspend fun list(
            search: String?,
            cursor: String?,
            filter: WorkflowStatusFilter,
        ): WorkflowPage {
            val page = api.list(search?.trim()?.takeIf(String::isNotEmpty), cursor, filter.queryValue)
            return WorkflowPage(page.workflows.map { it.toModel() }, page.nextCursor)
        }

        override suspend fun versions(id: String): List<WorkflowSnapshot> =
            api.versions(id).versions.map {
                WorkflowSnapshot(it.version, it.definition, it.resourceBindings)
            }

        override suspend fun version(
            id: String,
            version: Int,
        ): JsonObject = api.version(id, version).version.definition

        override suspend fun get(id: String): WorkflowRecord = api.workflow(id).workflow.toModel()

        override suspend fun capabilities(
            projectId: String?,
            search: String?,
            cursor: String?,
            conversationId: String?,
            limit: Int?,
        ): WorkflowCapabilities =
            api.requestCapabilities(projectId, search, cursor, conversationId, limit).let {
                WorkflowCapabilities(
                    it.runtimeProfiles.map { profile ->
                        profile.id
                    },
                    it.defaultProfile,
                    it.nodeKinds,
                    it.schemaVersions,
                    it.functions.map { fn ->
                        WorkflowFunction(
                            fn.name,
                            fn.description,
                            fn.parameters,
                            fn.outputSchema,
                            fn.approvalMode,
                            fn.registrationId,
                            fn.accountSource,
                        )
                    },
                    it.nextCursor,
                )
            }

        override suspend fun create(
            name: String,
            graph: JsonObject,
        ): WorkflowRecord =
            api
                .create(
                    buildJsonObject {
                        put("name", name)
                        put("draft", graph)
                    },
                ).workflow
                .toModel()

        override suspend fun rename(
            id: String,
            name: String,
            revision: Int,
        ): WorkflowRecord = api.update(id, etag(revision), buildJsonObject { put("name", name) }).workflow.toModel()

        override suspend fun archive(
            id: String,
            revision: Int,
        ): WorkflowRecord = api.update(id, etag(revision), buildJsonObject { put("status", "archived") }).workflow.toModel()

        override suspend fun save(
            id: String,
            graph: JsonObject,
            revision: Int,
            resourceBindings: JsonObject?,
        ): WorkflowRecord {
            val body =
                resourceBindings?.let {
                    buildJsonObject {
                        put("definition", graph)
                        put("resourceBindings", it)
                    }
                } ?: graph
            return api.save(id, etag(revision), body).workflow.toModel()
        }

        override suspend fun validate(
            id: String,
            graph: JsonObject,
            resourceBindings: JsonObject?,
        ): List<String> =
            api
                .validate(
                    id,
                    buildJsonObject {
                        put("draft", graph)
                        resourceBindings?.let { put("resourceBindings", it) }
                    },
                ).let {
                    if (it.valid) {
                        emptyList()
                    } else {
                        it.diagnostics
                            .map { error ->
                                listOfNotNull(error.nodeId, error.path?.takeIf(String::isNotEmpty), error.message).joinToString(" · ")
                            }.ifEmpty { listOf("Invalid definition.") }
                    }
                }

        override suspend fun publish(
            id: String,
            revision: Int,
            key: String,
        ): Int = api.publish(id, key, buildJsonObject { put("revision", revision) }).version.version

        override suspend fun bindings(id: String): List<WorkflowBinding> = api.bindings(id).bindings.map { it.toModel() }

        override suspend fun bind(
            id: String,
            body: JsonObject,
        ) {
            api.bind(id, body)
        }

        override suspend fun setBinding(
            id: String,
            binding: String,
            status: String,
        ) {
            api.setBinding(id, binding, buildJsonObject { put("status", status) })
        }

        override suspend fun retireBinding(
            id: String,
            binding: String,
        ) {
            val response = api.retireBinding(id, binding)
            if (!response.isSuccessful) throw retrofit2.HttpException(response)
        }

        override suspend fun export(
            id: String,
            version: Int?,
        ): JsonObject = api.export(id, version).template

        override suspend fun importTemplate(
            template: JsonObject,
            bindings: JsonObject,
            projectId: String?,
        ): WorkflowRecord =
            api
                .importTemplate(
                    buildJsonObject {
                        put("template", template)
                        put("bindings", bindings)
                        projectId?.let { put("projectId", it) }
                    },
                ).workflow
                .toModel()
    }

private class NetworkWorkflowExecutions(
    private val api: WorkflowApi,
) : WorkflowExecutions {
    override suspend fun start(
        id: String,
        version: Int,
        input: JsonElement,
        profile: String,
        key: String,
    ): WorkflowExecution =
        api
            .start(
                id,
                key,
                buildJsonObject {
                    put("version", version)
                    put("input", input)
                    put("runtimeProfile", profile)
                },
            ).execution
            .toModel()

    override suspend fun rerun(
        id: String,
        key: String,
    ): WorkflowExecution = api.rerun(id, key, buildJsonObject {}).execution.toModel()

    override suspend fun executions(id: String): List<WorkflowExecution> = api.executions(id).executions.map { it.toModel() }

    override suspend fun execution(id: String): WorkflowExecution = api.execution(id).execution.toModel()

    override suspend fun steps(id: String): List<WorkflowStep> = api.steps(id).steps.map { it.toModel() }

    override suspend fun events(
        id: String,
        after: Int,
    ): WorkflowEventPage =
        api.events(id, after).let { WorkflowEventPage(it.events.map { event -> event.toModel() }, it.nextCursor, it.highWater) }

    override suspend fun decide(
        id: String,
        stepId: String,
        decision: String,
        key: String,
    ) {
        api.decide(
            id,
            key,
            buildJsonObject {
                put("stepId", stepId)
                put("decision", decision)
            },
        )
    }

    override suspend fun cancel(
        id: String,
        key: String,
    ) {
        api.cancel(id, key, buildJsonObject {})
    }

    override suspend fun resolve(
        id: String,
        body: JsonObject,
        key: String,
    ) {
        api.resolve(id, key, body)
    }

    override suspend fun approval(id: String): WorkflowApproval = api.approval(id).approval.toModel()

    override suspend fun decideTool(
        id: String,
        decision: String,
        hash: String,
        key: String,
    ) {
        api.decideTool(
            id,
            key,
            buildJsonObject {
                put("decision", decision)
                put("requestHash", hash)
            },
        )
    }
}

private fun WorkflowRecordDto.toModel() = WorkflowRecord(id, name, revision, publishedVersion, draft, status, resourceBindings, projectId)

private fun WorkflowExecutionDto.toModel() =
    WorkflowExecution(
        id,
        workflowId,
        version,
        sequence,
        status,
        runtimeProfile,
        reason,
        output,
        rerunOfExecutionId,
        binding?.let { WorkflowBindingOrigin(it.id, it.generation, it.sourceId, it.eventId, it.watcherCheckId) },
    )

private fun WorkflowStepDto.toModel() =
    WorkflowStep(id, nodeId, kind, status, operationId, reference, output, mappedInput, supersedesOccurrenceId, supersededByOccurrenceId)

private fun WorkflowEventDto.toModel() = WorkflowEvent(sequence, type, createdAt)

private fun WorkflowApprovalDto.toModel() = WorkflowApproval(id, name, status, requestHash, argumentsPreview)

private fun WorkflowBindingDto.toModel() = WorkflowBinding(id, version, status, source)

private suspend fun WorkflowApi.requestCapabilities(
    projectId: String?,
    search: String?,
    cursor: String?,
    conversationId: String?,
    limit: Int?,
) = try {
    capabilities(projectId, search, cursor, conversationId, limit)
} catch (error: retrofit2.HttpException) {
    if (error.code() !in setOf(404, 501)) throw error
    throw UnsupportedOperationException(
        "This server does not offer workflows. A server with workflow support is required.",
        error,
    )
}
