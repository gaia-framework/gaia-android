package com.gaiaframework.code

import kotlinx.serialization.Serializable

/** An occurrence is opaque. It can change even if the same check fails on identical bytes. */
@Serializable
data class FailureEvidence(
    val id: String,
    val phase: String,
    val outcome: String,
    val retryCheck: Boolean = false,
    val revision: String? = null,
)

fun CodeSession.recoverableCheck(access: CodeCapabilities): Boolean {
    val evidence = failure ?: return false
    return checkConfigured != false &&
        access.failureRecovery &&
        access.supported &&
        access.canReview &&
        "rerun" in access.actions &&
        state == "failed" &&
        version > 0 &&
        accessMode != "read" &&
        !chatOnly &&
        queuedPrompt == null &&
        evidence.retryCheck &&
        evidence.id.isNotBlank() &&
        evidence.phase == "verification" &&
        evidence.outcome == "incomplete" &&
        !evidence.revision.isNullOrBlank() &&
        evidence.revision == review?.revision &&
        access.targets.any { it.id == targetId }
}

fun CodeSession.failureAcknowledged(projects: CodeProjects?): Boolean {
    val occurrence = failure?.id?.takeIf { it.isNotBlank() } ?: return false
    return projects?.item(id)?.acknowledgedFailureId == occurrence
}

fun CodeSession.acknowledgment(
    access: CodeCapabilities?,
    projects: CodeProjects?,
): ProjectChange.AcknowledgeFailure? {
    val evidence = failure ?: return null
    if (access?.failureRecovery != true || !access.projects || projects == null || evidence.id.isBlank()) return null
    if (rawAttention() != "failure" || access.archive && projects.archived(this)) return null
    return ProjectChange.AcknowledgeFailure(id, evidence.id, !failureAcknowledged(projects))
}

/** Classify a snapshot before applying a viewer's organization settings. Never revive stale prompts on stopped work. */
fun CodeSession.rawAttention(): String? {
    if (state in setOf("stopping", "stopped", "cancelled", "canceled")) return null
    if (state == "running" && question != null) return "question"
    if (state == "running" && approval != null) return "approval"
    if (state == "blocked") return "blocked"
    return when (attentionReason) {
        "question", "approval", "blocked", "failure" -> attentionReason
        "none" -> null
        else ->
            when {
                failure?.outcome == "unconfigured" -> null
                state == "failed" -> "failure"
                state == "review" && (failure?.outcome == "failed" || review?.checks?.any { it.status == "failed" } == true) -> "failure"
                else -> null
            }
    }
}

fun CodeSession.needsAttention(
    projects: CodeProjects?,
    access: CodeCapabilities?,
): Boolean {
    if (access?.archive == true && projects?.archived(this) == true) return false
    return when (rawAttention()) {
        null -> false
        "failure" -> access?.failureRecovery != true || !failureAcknowledged(projects)
        else -> true
    }
}

fun CodeSession.failureDescription(): String? {
    val saved = review?.let { it.diff.isNotBlank() || it.files.isNotEmpty() } == true
    val evidence = failure
    return when {
        state != "failed" && state != "review" -> null
        checkConfigured == false && state == "review" && review?.checks.isNullOrEmpty() -> "No check configured."
        evidence?.outcome == "unconfigured" -> "No check configured."
        evidence?.phase == "setup" -> "Workspace setup failed. Check access and host availability."
        evidence?.phase == "execution" -> "The task failed during execution. Inspect the activity before continuing."
        evidence?.outcome == "unknown" -> "The check outcome is unknown. Refresh and inspect activity before continuing."
        evidence?.outcome == "incomplete" && evidence.phase == "verification" ->
            if (saved) "Changes saved. Verification didn’t complete." else "Verification didn’t complete."
        evidence?.outcome == "failed" || review?.checks?.any { it.status == "failed" } == true -> "A check failed. Review the output."
        state == "failed" -> "The task failed. Inspect the activity before continuing."
        else -> null
    }
}

/** First-seen ordering, including when a later page replaces an older snapshot. */
fun List<CodeSession>.newestSessions(): List<CodeSession> {
    val unique = linkedMapOf<String, CodeSession>()
    for (session in this) {
        if (session.id.isNotBlank() && session.version > (unique[session.id]?.version ?: 0L)) unique[session.id] = session
    }
    return unique.values.toList()
}
