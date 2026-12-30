package com.gaiaframework.code

import kotlinx.serialization.Serializable

/** Read-only status of another repository started from the current task. Fetch its own session before acting. */
@Serializable
data class RelatedTask(
    val id: String,
    val targetId: String,
    val repository: String,
    val host: String,
    val branch: String,
    val version: Long,
    val state: String,
    val needsInput: Boolean,
    val revision: String? = null,
    val changedFiles: Int? = null,
    val checks: List<String> = emptyList(),
    val truncated: Boolean = false,
    val pullRequest: String? = null,
    val pullRequestReady: Boolean = false,
    val mergedSha: String? = null,
)
