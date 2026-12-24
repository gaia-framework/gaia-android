package com.gaiaframework.code

/** In-memory navigation, discarded when the account changes. */
data class SessionBrowser(
    val query: String = "",
    val projectId: String? = null,
    val archived: Boolean = false,
) {
    fun groups(
        sessions: List<CodeSession>,
        catalog: CodeProjects?,
        canArchive: Boolean,
    ): List<SessionGroup> {
        val project = catalog?.projects?.find { it.id == projectId }
        val term = query.trim()
        val filtered =
            sessions.filter { s ->
                (!canArchive || (catalog?.archived(s) == true) == archived) &&
                    (project == null || catalog.item(s.id)?.projectId == project.id) &&
                    (term.isEmpty() || listOf(s.title, s.repository, s.branch, s.host, s.state, s.model).any { it.contains(term, true) })
            }
        val (pinned, rest) = filtered.partition { catalog?.item(it.id)?.pinned == true }
        val assignments = rest.groupBy { catalog?.item(it.id)?.projectId }.toMutableMap()
        return buildList {
            if (pinned.isNotEmpty()) add(SessionGroup("Pinned", pinned))
            catalog?.projects?.sortedByDescending { it.pinned }?.forEach { entry ->
                val tasks = assignments.remove(entry.id)
                if (!tasks.isNullOrEmpty()) add(SessionGroup(entry.name, tasks, entry.pinned))
            }
            val leftovers = assignments.values.flatten()
            if (leftovers.isNotEmpty()) add(SessionGroup(if (catalog?.projects.isNullOrEmpty()) "Recent" else "Unassigned", leftovers))
        }
    }
}

data class SessionGroup(
    val title: String,
    val sessions: List<CodeSession>,
    val pinnedProject: Boolean = false,
)

/** Inspecting a task must not make it more recent. Only new work changes its position. */
fun List<CodeSession>.withSnapshot(summary: CodeSession): List<CodeSession> {
    val index = indexOfFirst { it.id == summary.id }
    if (index < 0) return listOf(summary) + this
    if (this[index].version > summary.version) throw CodeFailure(409)
    if (this[index].version < summary.version) return listOf(summary) + filterNot { it.id == summary.id }
    if (this[index] == summary) return this
    return toMutableList().apply { this[index] = summary }
}
