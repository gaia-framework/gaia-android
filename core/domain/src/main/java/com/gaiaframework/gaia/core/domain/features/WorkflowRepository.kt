package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.WorkflowApproval
import com.gaiaframework.gaia.core.model.WorkflowBinding
import com.gaiaframework.gaia.core.model.WorkflowCapabilities
import com.gaiaframework.gaia.core.model.WorkflowEventPage
import com.gaiaframework.gaia.core.model.WorkflowExecution
import com.gaiaframework.gaia.core.model.WorkflowPage
import com.gaiaframework.gaia.core.model.WorkflowRecord
import com.gaiaframework.gaia.core.model.WorkflowSnapshot
import com.gaiaframework.gaia.core.model.WorkflowStatusFilter
import com.gaiaframework.gaia.core.model.WorkflowStep
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

interface WorkflowRepository :
    WorkflowDefinitions,
    WorkflowExecutions

interface WorkflowDefinitions {
    suspend fun versions(id: String): List<WorkflowSnapshot>

    suspend fun version(
        id: String,
        version: Int,
    ): JsonObject

    suspend fun list(
        search: String?,
        cursor: String?,
        filter: WorkflowStatusFilter,
    ): WorkflowPage

    suspend fun get(id: String): WorkflowRecord

    suspend fun capabilities(
        projectId: String? = null,
        search: String? = null,
        cursor: String? = null,
        conversationId: String? = null,
        limit: Int? = null,
    ): WorkflowCapabilities

    suspend fun create(
        name: String,
        graph: JsonObject,
    ): WorkflowRecord

    suspend fun rename(
        id: String,
        name: String,
        revision: Int,
    ): WorkflowRecord

    suspend fun archive(
        id: String,
        revision: Int,
    ): WorkflowRecord

    suspend fun save(
        id: String,
        graph: JsonObject,
        revision: Int,
        resourceBindings: JsonObject? = null,
    ): WorkflowRecord

    suspend fun validate(
        id: String,
        graph: JsonObject,
        resourceBindings: JsonObject? = null,
    ): List<String>

    suspend fun publish(
        id: String,
        revision: Int,
        key: String,
    ): Int

    suspend fun bindings(id: String): List<WorkflowBinding>

    suspend fun bind(
        id: String,
        body: JsonObject,
    )

    suspend fun setBinding(
        id: String,
        binding: String,
        status: String,
    )

    suspend fun retireBinding(
        id: String,
        binding: String,
    )

    suspend fun export(
        id: String,
        version: Int?,
    ): JsonObject

    suspend fun importTemplate(
        template: JsonObject,
        bindings: JsonObject,
        projectId: String? = null,
    ): WorkflowRecord
}

interface WorkflowExecutions {
    suspend fun start(
        id: String,
        version: Int,
        input: JsonElement,
        profile: String,
        key: String,
    ): WorkflowExecution

    suspend fun rerun(
        id: String,
        key: String,
    ): WorkflowExecution

    suspend fun executions(id: String): List<WorkflowExecution>

    suspend fun execution(id: String): WorkflowExecution

    suspend fun steps(id: String): List<WorkflowStep>

    suspend fun events(
        id: String,
        after: Int,
    ): WorkflowEventPage

    suspend fun decide(
        id: String,
        stepId: String,
        decision: String,
        key: String,
    )

    suspend fun cancel(
        id: String,
        key: String,
    )

    suspend fun resolve(
        id: String,
        body: JsonObject,
        key: String,
    )

    suspend fun approval(id: String): WorkflowApproval

    suspend fun decideTool(
        id: String,
        decision: String,
        hash: String,
        key: String,
    )
}
