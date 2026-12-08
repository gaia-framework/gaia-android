package com.gaiaframework.gaia.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface WorkflowApi :
    WorkflowDefinitionsApi,
    WorkflowExecutionsApi

interface WorkflowDefinitionsApi {
    @GET("workflows/{id}/versions")
    suspend fun versions(
        @Path("id") id: String,
    ): WorkflowVersionListDto

    @GET("workflows/{id}/versions/{version}")
    suspend fun version(
        @Path("id") id: String,
        @Path("version") version: Int,
    ): WorkflowVersionResponseDto

    @GET("workflows")
    suspend fun list(
        @Query("search") search: String? = null,
        @Query("cursor") cursor: String? = null,
        @Query("status") status: String? = null,
    ): WorkflowListDto

    @GET("workflows/{id}")
    suspend fun workflow(
        @Path("id") id: String,
    ): WorkflowResponseDto

    @GET("workflow-capabilities")
    suspend fun capabilities(
        @Query("projectId") projectId: String? = null,
        @Query("search") search: String? = null,
        @Query("cursor") cursor: String? = null,
        @Query("conversationId") conversationId: String? = null,
        @Query("limit") limit: Int? = null,
    ): WorkflowCapabilitiesDto

    @POST("workflows")
    suspend fun create(
        @Body body: JsonObject,
    ): WorkflowResponseDto

    @PATCH("workflows/{id}")
    suspend fun update(
        @Path("id") id: String,
        @Header("If-Match") revision: String,
        @Body body: JsonObject,
    ): WorkflowResponseDto

    @PUT("workflows/{id}/draft")
    suspend fun save(
        @Path("id") id: String,
        @Header("If-Match") revision: String,
        @Body body: JsonObject,
    ): WorkflowResponseDto

    @POST("workflows/{id}/validations")
    suspend fun validate(
        @Path("id") id: String,
        @Body body: JsonObject,
    ): WorkflowValidationDto

    @POST("workflows/{id}/versions")
    suspend fun publish(
        @Path("id") id: String,
        @Header("Idempotency-Key") key: String,
        @Body body: JsonObject,
    ): WorkflowVersionResponseDto

    @GET("workflows/{id}/bindings")
    suspend fun bindings(
        @Path("id") id: String,
    ): WorkflowBindingsDto

    @POST("workflows/{id}/bindings")
    suspend fun bind(
        @Path("id") id: String,
        @Body body: JsonObject,
    ): WorkflowBindingResponseDto

    @PATCH("workflows/{id}/bindings/{binding}")
    suspend fun setBinding(
        @Path("id") id: String,
        @Path("binding") binding: String,
        @Body body: JsonObject,
    ): WorkflowBindingResponseDto

    @retrofit2.http.DELETE("workflows/{id}/bindings/{binding}")
    suspend fun retireBinding(
        @Path("id") id: String,
        @Path("binding") binding: String,
    ): retrofit2.Response<Unit>

    @GET("workflows/{id}/template")
    suspend fun export(
        @Path("id") id: String,
        @Query("version") version: Int?,
    ): WorkflowTemplateResponseDto

    @POST("workflows/imports")
    suspend fun importTemplate(
        @Body body: JsonObject,
    ): WorkflowResponseDto
}

interface WorkflowExecutionsApi {
    @POST("workflows/{id}/executions")
    suspend fun start(
        @Path("id") id: String,
        @Header("Idempotency-Key") key: String,
        @Body body: JsonObject,
    ): WorkflowExecutionResponseDto

    @GET("workflows/{id}/executions")
    suspend fun executions(
        @Path("id") id: String,
    ): WorkflowExecutionsDto

    @POST("workflow-executions/{id}/reruns")
    suspend fun rerun(
        @Path("id") id: String,
        @Header("Idempotency-Key") key: String,
        @Body body: JsonObject,
    ): WorkflowExecutionResponseDto

    @GET("workflow-executions/{id}")
    suspend fun execution(
        @Path("id") id: String,
    ): WorkflowExecutionResponseDto

    @GET("workflow-executions/{id}/steps")
    suspend fun steps(
        @Path("id") id: String,
    ): WorkflowStepsDto

    @GET("workflow-executions/{id}/events")
    suspend fun events(
        @Path("id") id: String,
        @Query("after") after: Int,
    ): WorkflowEventPageDto

    @POST("workflow-executions/{id}/signals")
    suspend fun decide(
        @Path("id") id: String,
        @Header("Idempotency-Key") key: String,
        @Body body: JsonObject,
    ): WorkflowExecutionResponseDto

    @POST("workflow-executions/{id}/cancellations")
    suspend fun cancel(
        @Path("id") id: String,
        @Header("Idempotency-Key") key: String,
        @Body body: JsonObject,
    ): WorkflowExecutionResponseDto

    @POST("workflow-executions/{id}/resolutions")
    suspend fun resolve(
        @Path("id") id: String,
        @Header("Idempotency-Key") key: String,
        @Body body: JsonObject,
    ): WorkflowExecutionResponseDto

    @GET("tool-operations/{id}/approval")
    suspend fun approval(
        @Path("id") id: String,
    ): WorkflowApprovalResponseDto

    @POST("tool-operations/{id}/approval/decisions")
    suspend fun decideTool(
        @Path("id") id: String,
        @Header("Idempotency-Key") key: String,
        @Body body: JsonObject,
    ): WorkflowApprovalResponseDto
}

@Serializable
data class WorkflowRecordDto(
    val id: String,
    val name: String,
    val revision: Int,
    val publishedVersion: Int? = null,
    val draft: JsonObject,
    val status: String,
    val projectId: String? = null,
    val resourceBindings: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class WorkflowExecutionDto(
    val id: String,
    val workflowId: String,
    val version: Int,
    val sequence: Int,
    val status: String,
    val runtimeProfile: String,
    val reason: String? = null,
    val output: JsonElement? = null,
    val rerunOfExecutionId: String? = null,
    val binding: WorkflowBindingOriginDto? = null,
)

@Serializable
data class WorkflowBindingOriginDto(
    val id: String,
    val generation: Int,
    val sourceId: String,
    val eventId: String,
    val watcherCheckId: String? = null,
)

@Serializable
data class WorkflowStepDto(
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

@Serializable
data class WorkflowEventDto(
    val sequence: Int,
    val type: String,
    val createdAt: String,
)

@Serializable
data class WorkflowApprovalDto(
    val id: String,
    val name: String,
    val status: String,
    val requestHash: String,
    val argumentsPreview: JsonElement,
)

@Serializable
data class WorkflowBindingDto(
    val id: String,
    val version: Int,
    val status: String,
    val source: JsonObject,
)

@Serializable
data class WorkflowListDto(
    val workflows: List<WorkflowRecordDto>,
    val nextCursor: String? = null,
)

@Serializable
data class WorkflowResponseDto(
    val workflow: WorkflowRecordDto,
)

@Serializable
data class WorkflowProfileDto(
    val id: String,
)

@Serializable
data class WorkflowFunctionDto(
    val name: String,
    val description: String = "",
    val parameters: JsonObject? = null,
    val outputSchema: JsonObject? = null,
    val approvalMode: String? = null,
    val registrationId: String? = null,
    val accountSource: String? = null,
)

@Serializable
data class WorkflowCapabilitiesDto(
    val runtimeProfiles: List<WorkflowProfileDto>,
    val defaultProfile: String,
    val nodeKinds: List<String>,
    val schemaVersions: List<Int> = listOf(1),
    val functions: List<WorkflowFunctionDto> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
data class WorkflowDiagnosticDto(
    val message: String,
    val path: String? = null,
    val nodeId: String? = null,
)

@Serializable
data class WorkflowValidationDto(
    val valid: Boolean,
    val diagnostics: List<WorkflowDiagnosticDto>,
)

@Serializable
data class WorkflowVersionDto(
    val version: Int,
    val definition: JsonObject,
    val resourceBindings: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class WorkflowVersionListDto(
    val versions: List<WorkflowVersionDto>,
)

@Serializable
data class WorkflowVersionResponseDto(
    val version: WorkflowVersionDto,
)

@Serializable
data class WorkflowExecutionResponseDto(
    val execution: WorkflowExecutionDto,
)

@Serializable
data class WorkflowExecutionsDto(
    val executions: List<WorkflowExecutionDto>,
)

@Serializable
data class WorkflowStepsDto(
    val steps: List<WorkflowStepDto>,
)

@Serializable
data class WorkflowEventPageDto(
    val events: List<WorkflowEventDto>,
    val nextCursor: Int,
    val highWater: Int,
)

@Serializable
data class WorkflowApprovalResponseDto(
    val approval: WorkflowApprovalDto,
)

@Serializable
data class WorkflowBindingResponseDto(
    val binding: WorkflowBindingDto,
)

@Serializable
data class WorkflowBindingsDto(
    val bindings: List<WorkflowBindingDto>,
)

@Serializable
data class WorkflowTemplateResponseDto(
    val template: JsonObject,
)
