package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

enum class WorkflowStatusFilter(
    val queryValue: String?,
) {
    Active("active"),
    Archived("archived"),
    All(null),
}

data class WorkflowPage(
    val records: List<WorkflowRecord>,
    val nextCursor: String?,
)

data class WorkflowRecord(
    val id: String,
    val name: String,
    val revision: Int,
    val publishedVersion: Int? = null,
    val draft: JsonObject,
    val status: String,
    val resourceBindings: JsonObject = JsonObject(emptyMap()),
    val projectId: String? = null,
) {
    val archived get() = status == "archived"
}

data class WorkflowExecution(
    val id: String,
    val workflowId: String,
    val version: Int,
    val sequence: Int,
    val status: String,
    val runtimeProfile: String,
    val reason: String? = null,
    val output: JsonElement? = null,
    val rerunOfExecutionId: String? = null,
    val binding: WorkflowBindingOrigin? = null,
)

data class WorkflowBindingOrigin(
    val id: String,
    val generation: Int,
    val sourceId: String,
    val eventId: String,
    val watcherCheckId: String? = null,
)

data class WorkflowStep(
    val id: String,
    val nodeId: String,
    val kind: String,
    val status: String,
    val operationId: String,
    val reference: String? = null,
    val output: JsonElement? = null,
    val mappedInput: JsonElement? = null,
    val supersedesOccurrenceId: String? = null,
    val supersededByOccurrenceId: String? = null,
)

data class WorkflowEvent(
    val sequence: Int,
    val type: String,
    val createdAt: String,
)

data class WorkflowApproval(
    val id: String,
    val name: String,
    val status: String,
    val requestHash: String,
    val argumentsPreview: JsonElement,
)

data class WorkflowBinding(
    val id: String,
    val version: Int,
    val status: String,
    val source: JsonObject,
)

data class WorkflowSnapshot(
    val version: Int,
    val definition: JsonObject,
    val resourceBindings: JsonObject = JsonObject(emptyMap()),
)

data class WorkflowFunction(
    val name: String,
    val description: String,
    val parameters: JsonObject?,
    val outputSchema: JsonObject?,
    val approvalMode: String?,
    val registrationId: String? = null,
    val accountSource: String? = null,
)

data class WorkflowCapabilities(
    val profiles: List<String>,
    val defaultProfile: String,
    val nodeKinds: List<String>,
    val schemaVersions: List<Int> = listOf(1),
    val functions: List<WorkflowFunction> = emptyList(),
    val nextCursor: String? = null,
)

data class WorkflowEventPage(
    val events: List<WorkflowEvent>,
    val nextCursor: Int,
    val highWater: Int,
)
