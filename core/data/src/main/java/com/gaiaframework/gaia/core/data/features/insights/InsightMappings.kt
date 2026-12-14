package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightActivity
import com.gaiaframework.gaia.core.model.insights.InsightDiagnostics
import com.gaiaframework.gaia.core.model.insights.InsightEvidence
import com.gaiaframework.gaia.core.model.insights.InsightHistoryItem
import com.gaiaframework.gaia.core.model.insights.InsightHistoryPreview
import com.gaiaframework.gaia.core.model.insights.InsightPage
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightPreview
import com.gaiaframework.gaia.core.model.insights.InsightReceipt
import com.gaiaframework.gaia.core.model.insights.InsightRevision
import com.gaiaframework.gaia.core.model.insights.InsightSource
import com.gaiaframework.gaia.core.model.insights.InsightSourceHealth
import com.gaiaframework.gaia.core.model.insights.InsightStatus
import com.gaiaframework.gaia.core.network.dto.insights.InsightDiagnosticsDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightEvidenceDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightHistoryPreviewDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightPageDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightPreferencesDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightPreviewDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightReceiptDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightSourceDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightStatusDto

internal fun InsightStatusDto.toDomain() =
    InsightStatus(
        available = available,
        shadow = shadow,
        running = running,
        oldestDueSeconds = oldestDueSeconds,
        modelEnabled = modelEnabled,
        actionsEnabled = actionsEnabled,
        serverTime = serverTime,
        notificationsEnabled = notificationsEnabled,
        voiceEnabled = voiceEnabled,
        reviewEnabled = reviewEnabled,
        modelRequestCeiling = modelRequestCeiling?.takeIf { it in 0..1000 },
        serverShadow = serverShadow,
        notificationCeiling = notificationCeiling?.takeIf { it in 0..100 },
        timedReminders = timedReminders,
        continuityEnabled = continuityEnabled,
        reliabilityEnabled = reliabilityEnabled,
        automaticRemindersEnabled = automaticRemindersEnabled,
    )

internal fun InsightPreferencesDto.toDomain() =
    InsightPreferences(
        revision = revision,
        enabled = enabled,
        paused = paused,
        level = level,
        categories = categories,
        sources = sources,
        timeZone = timeZone,
        quietStart = quietStart,
        quietEnd = quietEnd,
        dailyLimit = dailyLimit,
        briefingTime = briefingTime,
        voice = voice,
        personalize = personalize,
        model = model,
        investigate = investigate,
        toast = toast,
        push = push,
        semantic = semantic,
        dailyModelLimit = dailyModelLimit,
        clarifyDates = clarifyDates,
        shadow = shadow,
        respectAvailability = respectAvailability,
        reflectOnFeedback = reflectOnFeedback,
        focusUntil = focusUntil,
        reliability = reliability?.toDomain(),
    )

internal fun InsightDiagnosticsDto.toDomain() =
    InsightDiagnostics(
        lastSweepAt = lastSweepAt,
        pending = pending,
        staleLease = staleLease,
        modelRequests = modelRequests,
        interruptions = interruptions,
        sources = sources.map { InsightSourceHealth(it.source, it.status, it.checkedAt, it.retryAt) },
    )

internal fun InsightHistoryPreviewDto.toDomain() =
    InsightHistoryPreview(
        previewId = previewId,
        expiresAt = expiresAt,
        items = items.map { InsightHistoryItem(it.id, it.title, it.summary, it.source, it.observedAt) },
    )

internal fun InsightSourceDto.toDomain() =
    InsightSource(
        id = id,
        label = label,
        kind = kind,
        description = description,
    )

internal fun InsightPageDto.toDomain() =
    InsightPage(
        items = items.map { it.toDomain() },
        nextCursor = nextCursor,
    )

internal fun InsightDto.toDomain() =
    Insight(
        id = id,
        revision = revision,
        kind = kind,
        title = title,
        summary = summary,
        why = why,
        classification = classification,
        state = state,
        urgent = urgent,
        read = read,
        createdAt = createdAt,
        verifiedAt = verifiedAt,
        expiresAt = expiresAt,
        snoozedUntil = snoozedUntil,
        projectId = projectId,
        assistantId = assistantId,
        evidence = evidence.map { it.toDomain() },
        actions = actions,
        activity = activity.map { InsightActivity(it.action, it.status, it.at, it.conversationId, it.runId) },
        revisions = revisions.map { InsightRevision(it.revision, it.at, it.reason) },
        confirmedDueAt = confirmedDueAt,
        investigation = investigation?.takeIf(String::isNotBlank),
        priority = priority,
        planningNote = planningNote?.takeIf(String::isNotBlank),
        delivery = delivery?.toDomain(),
    )

internal fun InsightEvidenceDto.toDomain() =
    InsightEvidence(
        label = label,
        excerpt = excerpt,
        observedAt = observedAt,
        source = source,
        conversationId = conversationId,
        messageId = messageId,
        url = url,
    )

internal fun InsightPreviewDto.toDomain() =
    InsightPreview(
        id = id,
        title = title,
        description = description,
        expiresAt = expiresAt,
        requiresApproval = requiresApproval,
    )

internal fun InsightReceiptDto.toDomain() =
    InsightReceipt(
        status = status,
        summary = summary,
        conversationId = conversationId,
        runId = runId,
    )
