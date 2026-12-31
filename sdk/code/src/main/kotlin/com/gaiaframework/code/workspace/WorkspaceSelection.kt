package com.gaiaframework.code

/** Reserved server target for conversations that have no checkout yet. Never sent as a repository id. */
const val CHAT_TARGET = "@chat"

data class RepositorySelection(
    val targetId: String,
    val branchName: String? = null,
    val accessMode: String? = null,
    val baseBranch: String? = null,
    val additionalTargetIds: List<String>? = null,
) {
    init {
        require(targetId.isNotBlank() && targetId != CHAT_TARGET)
        requireWorkspace(targetId, accessMode, baseBranch, additionalTargetIds)
        require(branchName == null || validTaskBranch(branchName, baseBranch))
    }

    internal fun matches(result: CodeSession): Boolean =
        !result.chatOnly &&
            result.targetId == targetId &&
            (branchName == null || result.branch == branchName) &&
            (accessMode == null || result.accessMode == accessMode) &&
            (baseBranch == null || result.baseBranch == baseBranch)
}

/** A task can include its primary checkout and up to fifteen additional repositories. */
const val MAX_ADDITIONAL_TARGETS = 15

/** An omitted selection preserves the server group. An explicit empty list excludes every secondary workspace. */
internal fun requireWorkspace(
    targetId: String,
    accessMode: String?,
    baseBranch: String?,
    additionalTargetIds: List<String>?,
) {
    require(accessMode == null || accessMode in setOf("read", "workspace", "full"))
    require(baseBranch == null || baseBranch.isNotBlank() && baseBranch.none(Char::isISOControl))
    if (additionalTargetIds != null) {
        require(additionalTargetIds.size <= MAX_ADDITIONAL_TARGETS && additionalTargetIds.distinct().size == additionalTargetIds.size)
        require(additionalTargetIds.all { it != targetId && it.isNotBlank() })
    }
}
