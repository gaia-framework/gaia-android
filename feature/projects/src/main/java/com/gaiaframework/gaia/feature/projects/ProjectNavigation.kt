package com.gaiaframework.gaia.feature.projects

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.Project
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal sealed interface ProjectResult {
    class Chat(val id: String) : ProjectResult

    class Original(val name: String, val bytes: ByteArray) : ProjectResult
}

/** Memory-only drafts and pending screen actions owned by the signed-in session's ProjectsViewModel. */
internal class ProjectNavigation {
    private val result = MutableStateFlow<ProjectResult?>(null)
    internal val pendingResult = result.asStateFlow()

    internal fun claimResult(expected: ProjectResult) = result.compareAndSet(expected, null)

    fun complete(completed: ProjectResult) {
        close()
        result.value = completed
    }

    var draft by mutableStateOf(ProjectDialogDraft())
        private set

    val dialog get() = draft.kind
    var search by mutableStateOf("")

    fun open(kind: String, state: ProjectUiState) {
        draft = ProjectDialogDraft(kind, state.current, state.models.firstOrNull()?.id.orEmpty())
    }

    fun close() {
        draft = ProjectDialogDraft()
    }

    fun reset() {
        result.value = null
        close()
        search = ""
    }
}

internal class ProjectDialogDraft(
    val kind: String = "",
    project: Project? = null,
    firstModel: String = "",
) {
    var name by mutableStateOf(project?.name.orEmpty())
    var instructions by mutableStateOf(project?.instructions.orEmpty())
    var mode by mutableStateOf(project?.memoryMode ?: "default")
    var assistant by mutableStateOf(if (kind == "chat") "inherit" else project?.defaultAssistantId.orEmpty())
    var model by mutableStateOf(firstModel)
    var memory by mutableStateOf("")
    var target by mutableStateOf(project?.id.orEmpty())
    var selected by mutableStateOf<String?>(null)
}
