package com.gaiaframework.gaia.feature.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.ProjectsRepository
import com.gaiaframework.gaia.core.model.Project
import com.gaiaframework.gaia.core.model.ProjectChat
import com.gaiaframework.gaia.core.model.ProjectChoice
import com.gaiaframework.gaia.core.model.ProjectContextItem
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ProjectSection(val label: String) {
    CHATS("Chats"),
    KNOWLEDGE("Knowledge"),
    MEMORIES("Memories"),
}

data class ProjectUiState(
    val projects: List<Project> = emptyList(),
    val current: Project? = null,
    val section: ProjectSection = ProjectSection.CHATS,
    val chats: List<ProjectChat> = emptyList(),
    val assistants: List<ProjectChoice> = emptyList(),
    val models: List<ProjectChoice> = emptyList(),
    val memories: List<ProjectContextItem> = emptyList(),
    val documents: List<ProjectContextItem> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class ProjectsViewModel @Inject constructor(private val repository: ProjectsRepository) :
    ViewModel() {
    private val data = MutableStateFlow(ProjectUiState())
    val state = data.asStateFlow()
    internal val navigation = ProjectNavigation()
    private val operations = Mutex()

    fun downloadOriginal(id: String, name: String) = perform {
        val bytes = original(id)
        navigation.complete(ProjectResult.Original(name, bytes))
    }

    internal fun startChat(project: String, model: String, assistant: String?) = perform {
        val id = createChat(project, model, assistant)
        navigation.complete(ProjectResult.Chat(id))
        refreshAfterWrite { reload(project) }
    }

    var pendingUploadProject: String? = null
    var pendingExport: ByteArray? = null

    init {
        refresh()
    }

    fun perform(action: suspend ProjectsRepository.() -> Unit) {
        if (!data.value.busy) enqueueOperation(action)
    }

    // A returned picker result is single-use. Queue it if another request is finishing.
    @Suppress("TooGenericExceptionCaught")
    fun enqueueOperation(action: suspend ProjectsRepository.() -> Unit) {
        viewModelScope.launch {
            operations.withLock {
                data.update { it.copy(busy = true, error = null) }
                try {
                    repository.action()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    setError(failure.localizedMessage ?: "The request failed. Refresh and try again.")
                } finally {
                    data.update { it.copy(busy = false) }
                }
            }
        }
    }

    fun setError(message: String?) {
        data.update { it.copy(error = message) }
    }

    fun refresh() = perform { reload(data.value.current?.id) }

    fun select(id: String?) = perform {
        if (data.value.current?.id != id) navigation.reset()
        data.update {
            it.copy(
                current = it.projects.find { item -> item.id == id },
                section = ProjectSection.CHATS,
                chats = emptyList(),
                memories = emptyList(),
                documents = emptyList(),
            )
        }
        reload(id)
    }

    suspend fun reload(id: String?) {
        val projects = repository.list()
        val project = projects.find { it.id == id }
        if (data.value.current?.id != project?.id) navigation.reset()
        data.update { it.copy(projects = projects, current = project) }
        if (project != null) {
            val chats = repository.chats()
            data.update { it.copy(chats = chats) }
        }
    }

    fun choices(forChat: Boolean, show: () -> Unit) = perform {
        val assistants = assistants()
        val models = if (forChat) models() else emptyList()
        data.update { it.copy(assistants = assistants, models = models) }
        show()
    }

    fun acceptProject(project: Project) {
        if (data.value.current?.id != project.id) navigation.reset()
        data.update {
            val projects =
                (it.projects.filterNot { row -> row.id == project.id } + project).sortedWith(
                    compareByDescending<Project> { row -> row.pinned }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { row -> row.name }
                )
            if (it.current?.id == project.id) {
                it.copy(projects = projects, current = project)
            } else {
                it.copy(
                    projects = projects,
                    current = project,
                    section = ProjectSection.CHATS,
                    chats = emptyList(),
                    documents = emptyList(),
                    memories = emptyList(),
                )
            }
        }
    }

    fun forgetProject(id: String) {
        navigation.reset()
        data.update {
            it.copy(
                projects = it.projects.filterNot { row -> row.id == id },
                current = null,
                section = ProjectSection.CHATS,
                chats = emptyList(),
                documents = emptyList(),
                memories = emptyList(),
            )
        }
    }

    // The write has already completed. A failed read must never turn it into a retryable write.
    @Suppress("TooGenericExceptionCaught")
    suspend fun refreshAfterWrite(refresh: suspend () -> Unit) {
        try {
            refresh()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            setError("Saved. Refresh to see the latest changes.")
        }
    }

    fun uploadFile(id: String, read: suspend () -> Pair<String, ByteArray>) = enqueueOperation {
        val (name, bytes) = read()
        upload(id, name, bytes)
        refreshAfterWrite { refreshContext(id, true) }
    }

    override fun onCleared() {
        navigation.reset()
        pendingExport = null
        pendingUploadProject = null
        data.value = ProjectUiState()
    }

    fun selectSection(section: ProjectSection) {
        val project = data.value.current ?: return
        data.update { it.copy(section = section) }
        if (section != ProjectSection.CHATS) context(project.id, section == ProjectSection.KNOWLEDGE)
    }

    fun context(id: String, knowledge: Boolean) = perform { refreshContext(id, knowledge) }

    suspend fun refreshContext(id: String, knowledge: Boolean) {
        if (data.value.current?.id != id) return
        if (knowledge) {
            val rows = repository.documents(id)
            data.update { if (it.current?.id == id) it.copy(documents = rows) else it }
        } else {
            val rows = repository.memories(id)
            data.update { if (it.current?.id == id) it.copy(memories = rows) else it }
        }
    }
}
