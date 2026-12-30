package com.gaiaframework.code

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
