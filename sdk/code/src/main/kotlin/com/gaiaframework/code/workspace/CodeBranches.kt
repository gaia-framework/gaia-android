package com.gaiaframework.code

import kotlinx.serialization.Serializable

/** Approved starting points for a single target. These are distinct from a new task's working branch. */
@Serializable
data class CodeBranches(
    val branches: List<String>,
    val defaultBranch: String,
    val truncated: Boolean = false,
) {
    init {
        require(branches.size <= 500 && branches.firstOrNull() == defaultBranch)
        require(branches.all { it.isNotBlank() && it.none(Char::isISOControl) })
    }
}
