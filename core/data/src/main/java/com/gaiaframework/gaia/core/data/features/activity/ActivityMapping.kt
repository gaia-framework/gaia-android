package com.gaiaframework.gaia.core.data.features.activity

import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityIssue
import com.gaiaframework.gaia.core.model.activity.ActivityCounts
import com.gaiaframework.gaia.core.model.activity.ActivityItem
import com.gaiaframework.gaia.core.model.activity.ActivityPage
import com.gaiaframework.gaia.core.model.activity.AppointmentChoice
import com.gaiaframework.gaia.core.model.activity.AppointmentChoices
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.AssignmentCommand
import com.gaiaframework.gaia.core.model.activity.AssignmentEvent
import com.gaiaframework.gaia.core.model.activity.AssignmentReference
import com.gaiaframework.gaia.core.model.activity.AssignmentStep
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.network.dto.activity.ActivityItemDto
import com.gaiaframework.gaia.core.network.dto.activity.ActivityPageDto
import com.gaiaframework.gaia.core.network.dto.activity.AppointmentChoicesDto
import com.gaiaframework.gaia.core.network.dto.activity.AssignmentStepDto
import java.time.Instant

private val activeStates = setOf("proposed", "monitoring", "waiting", "review", "paused", "running", "uncertain")

private val calendarKey = Regex("[A-Za-z0-9_-]{43}")

internal fun AppointmentChoicesDto.toChoices(): AppointmentChoices {
    val choices =
        items
            .mapNotNull {
                val key = it.label.split(' ').getOrNull(1) ?: return@mapNotNull null
                if (!calendarKey.matches(key) || it.label != "appointment $key 1 ${it.startsAt}") return@mapNotNull null
                if (runCatching { Instant.parse(it.startsAt) }.isFailure) return@mapNotNull null
                AppointmentChoice(it.label, it.title, it.startsAt)
            }.distinctBy { it.label }
    return AppointmentChoices(choices, incomplete || items.size != choices.size)
}

internal fun ActivityPageDto.toPage() =
    ActivityPage(items.map { it.toItem() }, nextCursor, ActivityCounts(needsYou, active, asOf, partial), partial)

private fun ActivityItemDto.toItem() =
    ActivityItem(
        id,
        source,
        sourceId,
        title,
        status,
        detail,
        updatedAt,
        revision,
        needsYou,
        conversationId,
        projectId,
        assistantId,
        nextCheckAt,
        done,
        total,
        changeLimit,
        changesUsed,
    )

internal fun ActivityItemDto.toAssignment(expectedId: String? = null): Assignment {
    if (!matchesAssignment(expectedId)) {
        throw ActivityFailure(ActivityIssue.Unavailable)
    }
    val known = DelegatedPermission.entries.any { it.name.lowercase() == permission }
    val supported = status in activeStates && known
    return Assignment(
        item = toItem(),
        objective = objective.required(),
        permission = permission.required(),
        expiresAt = expiresAt.required(),
        steps =
            steps.required().map {
                AssignmentStep(
                    it.label,
                    it.kind,
                    it.status,
                    it.detail,
                    it.verifiedAt,
                    it.version,
                    it.executionId,
                    it.authorizedAt,
                    it.dependsOn,
                    it.verifiedPatch(),
                )
            },
        events = events.map { AssignmentEvent(it.at, it.message) },
        result = result,
        actions =
            AssignmentCommand.entries.filterTo(mutableSetOf()) {
                known && it.wireName in actions && it.allowedFor(status)
            },
        replaces = replaces?.let { AssignmentReference(it.id, it.revision) },
        goalId = goalId,
        canStart = supported && permission !in setOf("selected", "release") && status == "proposed" && "start" in actions,
    )
}

private fun AssignmentCommand.allowedFor(status: String): Boolean =
    when {
        feedbackLabel != null -> status in setOf("completed", "failed", "uncertain")
        this == AssignmentCommand.Audit || this == AssignmentCommand.Acknowledge -> status == "completed"
        this == AssignmentCommand.Stop && status == "completed" -> true
        else -> status in activeStates
    }

private fun ActivityItemDto.matchesAssignment(expectedId: String?) =
    source == "delegation" && sourceId.isNotBlank() && (expectedId == null || expectedId == sourceId)

private fun <T> T?.required(): T = this ?: throw ActivityFailure(ActivityIssue.Unsupported)

private const val MAX_PATCH_BYTES = 128 * 1024

private fun AssignmentStepDto.verifiedPatch(): String? {
    if (kind != "apply-patch" && !(kind == "patch" && status == "verified")) return null
    return patch?.takeIf { it.isNotBlank() && it.length <= MAX_PATCH_BYTES && it.encodeToByteArray().size <= MAX_PATCH_BYTES }
}
