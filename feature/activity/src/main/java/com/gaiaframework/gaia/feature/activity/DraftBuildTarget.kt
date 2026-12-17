package com.gaiaframework.gaia.feature.activity

/** The reviewed draft must identify one commit for the suggested repository. */
internal fun String.matchesDraft(steps: List<String>): Boolean {
    if (!isPinnedBuildCheck()) return false
    val (_, repository, commit) = split(' ', limit = 4)
    val actions = steps.map { it.dependencies().title }
    if (this in actions) return false
    return actions.mapNotNull { it.commitFor(repository) }.toSet() == setOf(commit)
}

private fun String.commitFor(repository: String): String? {
    val fields = split(' ')
    if (fields.size < 4 || fields[1].substringBefore('#') != repository) return null
    return when (fields[0]) {
        "build" -> fields[2]
        "sync" -> fields[2].takeIf { fields.size == 4 }
        "dependency" -> fields[2].takeIf { fields.size == 5 }
        "published" -> fields.last().takeIf { fields.size == 4 }
        "merged", "provenance" -> fields.last().takeIf { fields.size == 5 }
        else -> null
    }
}
