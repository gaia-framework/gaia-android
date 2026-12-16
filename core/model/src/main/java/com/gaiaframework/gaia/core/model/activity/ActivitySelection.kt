package com.gaiaframework.gaia.core.model.activity

import com.gaiaframework.gaia.core.model.insights.InsightScope

data class AssignmentReference(
    val id: String,
    val revision: Long,
)

data class SelectionSignal(
    val scope: InsightScope,
    val deviceSessionId: String,
    val sequence: Long,
    val observedAt: String,
    val assignment: AssignmentReference? = null,
    val url: String? = null,
)

class ActivitySelection(
    val deviceSessionId: String,
    val selectionId: String,
    val scope: InsightScope,
    val title: String,
    val expiresAt: String,
)

data class SelectedPlan(
    val steps: List<String>,
    val objective: String?,
)

private val canonicalGitHub =
    Regex(
        "https://github\\.com/[A-Za-z0-9_-]{1,100}/[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}/" +
            "(pull/[1-9][0-9]{0,8}|releases/tag/[A-Za-z0-9_][A-Za-z0-9_.-]{0,99})",
    )

fun gitHubSelection(text: String): String? =
    text
        .trim()
        .substringBefore('#')
        .substringBefore('?')
        .removeSuffix("/")
        .takeIf(canonicalGitHub::matches)
