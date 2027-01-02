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
        if (canArchive && catalog == null) return emptyList()
        val project = catalog?.projects?.find { it.id == projectId }
        val term = query.trim()
        val pinned = mutableListOf<CodeSession>()
        val assignments = linkedMapOf<String?, MutableList<CodeSession>>()
        for (session in sessions.newestSessions()) {
            val membership = catalog?.item(session.id)
            val hiddenByArchive = canArchive && (catalog?.archived(session) == true) != archived
            val outsideProject = project != null && membership?.projectId != project.id
            if (hiddenByArchive || outsideProject || !session.matches(term)) continue
            if (membership?.pinned == true) {
                pinned.add(session)
            } else {
                assignments.getOrPut(membership?.projectId) { mutableListOf() }.add(session)
            }
        }
        return groupedByProject(pinned, assignments, catalog)
    }

    private fun groupedByProject(
        pinned: List<CodeSession>,
        assignments: MutableMap<String?, MutableList<CodeSession>>,
        catalog: CodeProjects?,
    ): List<SessionGroup> =
        buildList {
            if (pinned.isNotEmpty()) add(SessionGroup("Pinned", pinned))
            catalog?.projects?.sortedByDescending { it.pinned }?.forEach { entry ->
                val tasks = assignments.remove(entry.id)
                if (!tasks.isNullOrEmpty()) add(SessionGroup(entry.name, tasks, entry.pinned))
            }
            val leftovers = assignments.values.singleOrNull() ?: assignments.values.flatten()
            if (leftovers.isNotEmpty()) add(SessionGroup(if (catalog?.projects.isNullOrEmpty()) "Recent" else "Unassigned", leftovers))
        }

    private fun CodeSession.matches(term: String): Boolean =
        term.isEmpty() ||
            title.contains(term, ignoreCase = true) ||
            repository.contains(term, ignoreCase = true) ||
            branch.contains(term, ignoreCase = true) ||
            host.contains(term, ignoreCase = true) ||
            state.contains(term, ignoreCase = true) ||
            model.contains(term, ignoreCase = true)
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
