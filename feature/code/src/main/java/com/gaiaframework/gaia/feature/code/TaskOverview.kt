package com.gaiaframework.gaia.feature.code

import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.SessionGroup
import com.gaiaframework.code.acknowledgment
import com.gaiaframework.code.needsAttention

internal enum class TaskStatus(
    val title: String,
) {
    ALL("All sessions"),
    ATTENTION("Needs attention"),
    ACTIVE("In progress"),
    REVIEW("Ready for review"),
}

/** All status counts refer to the same unique, nonarchived rows within the current project and query. */
internal class TaskOverview(
    state: CodeState,
) {
    private val canArchive = state.permissions?.archive == true
    val waiting = canArchive && state.projects == null
    private val recent = state.browser.copy(archived = false).groups(state.sessions, state.projects, canArchive)
    private val archived = if (canArchive) state.browser.copy(archived = true).groups(state.sessions, state.projects, true) else emptyList()
    private val results =
        TaskStatus.entries.associateWith { status ->
            recent.mapNotNull { group ->
                val rows = group.sessions.filter { status.matches(it, state) }
                group.copy(sessions = rows).takeIf { rows.isNotEmpty() }
            }
        }
    val archivedCount = archived.sumOf { it.sessions.size }
    val visible: List<SessionGroup> = if (canArchive && state.browser.archived) archived else results.getValue(state.status)

    fun count(status: TaskStatus) = results.getValue(status).sumOf { it.sessions.size }

    private fun TaskStatus.matches(
        task: CodeSession,
        state: CodeState,
    ) = when (this) {
        TaskStatus.ALL -> true
        TaskStatus.ATTENTION -> task.needsAttention(state.projects, state.permissions)
        TaskStatus.ACTIVE -> task.active
        TaskStatus.REVIEW -> task.state == "review"
    }
}

internal fun CodeState.accepts(
    change: ProjectChange,
    catalog: CodeProjects,
): Boolean {
    if (change !is ProjectChange.AcknowledgeFailure) return true
    val task = sessions.singleOrNull { it.id == change.sessionId } ?: return false
    val expected = task.acknowledgment(permissions, catalog) ?: return false
    return change.failureId == expected.failureId && change.acknowledged == expected.acknowledged
}
