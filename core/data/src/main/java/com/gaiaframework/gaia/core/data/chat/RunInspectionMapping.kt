package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.InspectionEvent
import com.gaiaframework.gaia.core.model.InspectionNode
import com.gaiaframework.gaia.core.model.InspectionTree
import com.gaiaframework.gaia.core.model.RunContext
import com.gaiaframework.gaia.core.model.RunDiagnostics
import com.gaiaframework.gaia.core.model.RunFeedback
import com.gaiaframework.gaia.core.model.RunInspection
import com.gaiaframework.gaia.core.model.RunOperation
import com.gaiaframework.gaia.core.model.RunUsage
import com.gaiaframework.gaia.core.network.dto.InspectionEventDto
import com.gaiaframework.gaia.core.network.dto.InspectionNodeDto
import com.gaiaframework.gaia.core.network.dto.InspectionTreeDto
import com.gaiaframework.gaia.core.network.dto.RunContextDto
import com.gaiaframework.gaia.core.network.dto.RunDiagnosticsDto
import com.gaiaframework.gaia.core.network.dto.RunFeedbackDto
import com.gaiaframework.gaia.core.network.dto.RunInspectionDto
import com.gaiaframework.gaia.core.network.dto.RunOperationDto
import com.gaiaframework.gaia.core.network.dto.RunUsageDto

internal fun RunInspectionDto.toInspectionModel(): RunInspection =
    RunInspection(
        runId = runId,
        status = status,
        createdAt = createdAt,
        completedAt = completedAt,
        statusDetail = statusDetail,
        origin = origin,
        model = model,
        admissionTraceId = admissionTraceId,
        context = context.toInspectionModel(),
        usage = usage.toInspectionModel(),
        timeline = timeline.map { it.toInspectionModel() },
        gaps = gaps,
        diagnostics = diagnostics?.toInspectionModel(),
        tree = tree?.toInspectionModel(),
        feedbackEnabled = feedbackEnabled,
        feedback = feedback?.toInspectionModel(),
        versions = versions?.toInspectionModel(),
        team = team?.toInspectionModel(),
    )

internal fun RunContextDto.toInspectionModel(): RunContext =
    RunContext(
        historyMessages = historyMessages,
        availableTools = availableTools,
        scope = scope,
        memoryClaims = memoryClaims,
        compactions = compactions,
        contextCountingSkips = contextCountingSkips,
    )

internal fun RunUsageDto.toInspectionModel(): RunUsage =
    RunUsage(
        inputTokens = inputTokens,
        outputTokens = outputTokens,
        cachedInputTokens = cachedInputTokens,
        reasoningOutputTokens = reasoningOutputTokens,
        reportedCostMicroUnits = reportedCostMicroUnits,
        estimatedCostMicroUnits = estimatedCostMicroUnits,
        reservations = reservations,
        missingTokenReports = missingTokenReports,
        unpriced = unpriced,
    )

internal fun InspectionEventDto.toInspectionModel(): InspectionEvent =
    InspectionEvent(
        kind = kind,
        at = at,
        state = state,
        status = status,
        usage = usage?.toInspectionModel(),
        name = name,
        decidedAt = decidedAt,
        completedAt = completedAt,
        reservedCostMicroUnits = reservedCostMicroUnits,
        runId = runId,
    )

internal fun RunDiagnosticsDto.toInspectionModel(): RunDiagnostics =
    RunDiagnostics(
        operations = operations.map { it.toInspectionModel() },
        truncated = truncated,
        context = context,
        warnings = warnings,
    )

internal fun RunOperationDto.toInspectionModel(): RunOperation =
    RunOperation(
        kind = kind,
        at = at,
        status = status,
        durationMs = durationMs,
        name = name,
        provider = provider,
        model = model,
        reason = reason,
        httpStatus = httpStatus,
        waitMs = waitMs,
        retries = retries,
        inputTokens = inputTokens,
        outputTokens = outputTokens,
    )

internal fun InspectionTreeDto.toInspectionModel(): InspectionTree =
    InspectionTree(
        nodes = nodes.map { it.toInspectionModel() },
        usage = usage.toInspectionModel(),
        partial = partial,
    )

internal fun InspectionNodeDto.toInspectionModel(): InspectionNode =
    InspectionNode(
        runId = runId,
        status = status,
        createdAt = createdAt,
        usage = usage.toInspectionModel(),
        completedAt = completedAt,
        parentRunId = parentRunId,
        model = model,
    )

internal fun RunFeedbackDto.toInspectionModel(): RunFeedback =
    RunFeedback(
        rating = rating,
        reason = reason,
    )
