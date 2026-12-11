package com.gaiaframework.gaia.feature.memory.identity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.IdentityRepository
import com.gaiaframework.gaia.core.domain.features.ProjectsRepository
import com.gaiaframework.gaia.core.model.IdentityEdit
import com.gaiaframework.gaia.core.model.IdentityEntry
import com.gaiaframework.gaia.core.model.IdentityFilter
import com.gaiaframework.gaia.core.model.IdentityKind
import com.gaiaframework.gaia.core.model.IdentityMode
import com.gaiaframework.gaia.core.model.IdentitySettings
import com.gaiaframework.gaia.core.model.IdentitySupportingRecords
import com.gaiaframework.gaia.core.model.Project
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class IdentityUiState(
    val assistantId: String? = null,
    val assistantName: String? = null,
    val settings: IdentitySettings? = null,
    val filter: IdentityFilter = IdentityFilter(),
    val projects: List<Project> = emptyList(),
    val profile: List<IdentityEntry> = emptyList(),
    val latestReflection: IdentityEntry? = null,
    val journal: List<IdentityEntry> = emptyList(),
    val nextCursor: String? = null,
    val changesCursor: String? = null,
    val changesLoading: Boolean = false,
    val changesError: Boolean = false,
    val changes: List<IdentityEntry> = emptyList(),
    val shared: Boolean = false,
    val detail: IdentityEntry? = null,
    val revisions: List<IdentityEntry> = emptyList(),
    val supporting: IdentitySupportingRecords? = null,
    val busy: Boolean = false,
    val error: Boolean = false,
    val queued: Int? = null,
)

@HiltViewModel
class IdentityViewModel
    @Inject
    constructor(
        private val repository: IdentityRepository,
        private val projects: ProjectsRepository,
        private val assistants: AssistantRepository,
    ) : ViewModel() {
        private var openedScope: Pair<String?, String?>? = null
        private val detailTrail = ArrayDeque<String>()
        private var changesJob: Job? = null
        private val mutable = MutableStateFlow(IdentityUiState())
        val state = mutable.asStateFlow()

        fun open(
            assistantId: String?,
            projectId: String? = null,
        ) {
            val scope = assistantId to projectId
            if (openedScope == scope && (mutable.value.busy || mutable.value.settings != null)) return
            openedScope = scope
            changesJob?.cancel()
            detailTrail.clear()
            mutable.value = IdentityUiState(assistantId = assistantId, filter = IdentityFilter(projectId = projectId))
            request { snapshot ->
                load(snapshot)
                val choices = projects.list()
                val name = assistantId?.let { assistants.assistant(it).name }
                mutable.update { it.copy(projects = choices, assistantName = name) }
            }
        }

        fun refresh() = request { load(it) }

        fun filter(filter: IdentityFilter) =
            request { snapshot ->
                mutable.update { it.copy(filter = filter, journal = emptyList(), profile = emptyList(), nextCursor = null, queued = null) }
                load(snapshot.copy(filter = filter))
            }

        fun more() =
            request { snapshot ->
                val cursor = snapshot.nextCursor ?: return@request
                val page = repository.journal(snapshot.assistantId, snapshot.filter, cursor)
                mutable.update {
                    it.copy(
                        journal = (it.journal + page.entries).distinctBy(IdentityEntry::id),
                        nextCursor = page.nextCursor,
                    )
                }
            }

        fun loadChanges(older: Boolean = false) {
            val snapshot = mutable.value
            if (older && (snapshot.changesCursor == null || snapshot.changesLoading)) return
            changesJob?.cancel()
            mutable.update {
                it.copy(changes = if (older) it.changes else emptyList(), changesError = false, changesLoading = true)
            }
            changesJob =
                viewModelScope.launch {
                    try {
                        val project = snapshot.filter.projectId.takeUnless { it == "personal" }
                        val page = repository.changes(snapshot.assistantId, project, snapshot.changesCursor.takeIf { older })
                        mutable.update {
                            it.copy(
                                changes = it.changes + page.entries,
                                changesCursor = page.nextCursor,
                                changesLoading = false,
                            )
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        mutable.update { it.copy(changesError = true, changesLoading = false) }
                    }
                }
        }

        fun share(entry: IdentityEntry) =
            request { snapshot ->
                val id = snapshot.assistantId ?: return@request
                repository.share(id, entry)
                closeDetail()
                mutable.update { it.copy(shared = true) }
            }

        fun mode(mode: IdentityMode) =
            request { snapshot ->
                val current = snapshot.settings ?: return@request
                val settings = repository.setMode(snapshot.assistantId, mode, current.revision)
                mutable.update { it.copy(settings = settings) }
            }

        fun inspect(
            entryId: String,
            related: Boolean = false,
        ) = request { snapshot ->
            val revisions = repository.revisions(snapshot.assistantId, entryId)
            val entry = revisions.maxByOrNull(IdentityEntry::revision) ?: return@request
            val supporting = repository.supporting(snapshot.assistantId, entryId)
            if (related) snapshot.detail?.id?.let(detailTrail::addLast) else detailTrail.clear()
            mutable.update { it.copy(detail = entry, revisions = revisions, supporting = supporting) }
        }

        suspend fun impact(entryId: String?) = repository.impact(mutable.value.assistantId, entryId)

        fun previousDetail() {
            if (mutable.value.busy) return
            val previous = detailTrail.lastOrNull()
            if (previous == null) {
                closeDetail()
            } else {
                request { snapshot ->
                    val revisions = repository.revisions(snapshot.assistantId, previous)
                    val current = revisions.maxByOrNull(IdentityEntry::revision) ?: return@request closeDetail()
                    val supporting = repository.supporting(snapshot.assistantId, previous)
                    detailTrail.removeLastOrNull()
                    mutable.update { it.copy(detail = current, revisions = revisions, supporting = supporting) }
                }
            }
        }

        fun closeDetail() {
            detailTrail.clear()
            mutable.update { it.copy(detail = null, revisions = emptyList(), supporting = null) }
        }

        fun change(
            entry: IdentityEntry,
            edit: IdentityEdit,
        ) = request { snapshot ->
            repository.update(snapshot.assistantId, entry.id, edit)
            closeDetail()
            load(snapshot)
        }

        fun forget(entry: IdentityEntry) =
            request { snapshot ->
                repository.forget(snapshot.assistantId, entry.id, entry.revision)
                closeDetail()
                load(snapshot)
            }

        fun reflect() =
            request { snapshot ->
                val project = snapshot.filter.projectId.takeUnless { it == "personal" }
                val count = repository.reflect(snapshot.assistantId, project)
                val settings = repository.settings(snapshot.assistantId)
                mutable.update { it.copy(queued = count, settings = settings) }
            }

        fun reset() =
            request { snapshot ->
                repository.reset(snapshot.assistantId)
                closeDetail()
                load(snapshot)
            }

        private suspend fun load(snapshot: IdentityUiState) {
            val settings = repository.settings(snapshot.assistantId)
            val profile = repository.profile(snapshot.assistantId, snapshot.filter.projectId.takeUnless { it == "personal" })
            val page = repository.journal(snapshot.assistantId, snapshot.filter, null)
            val reflectionFilter =
                IdentityFilter(kind = IdentityKind.REFLECTION, projectId = snapshot.filter.projectId ?: "personal", limit = 1)
            val latest = repository.journal(snapshot.assistantId, reflectionFilter, null).entries.firstOrNull()
            mutable.update {
                it.copy(
                    settings = settings,
                    profile = profile,
                    latestReflection = latest,
                    journal = page.entries,
                    nextCursor = page.nextCursor,
                )
            }
        }

        private fun request(action: suspend (IdentityUiState) -> Unit) {
            val snapshot = mutable.value
            if (snapshot.busy) return
            mutable.update { it.copy(busy = true, error = false) }
            viewModelScope.launch {
                try {
                    action(snapshot)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    mutable.update { it.copy(error = true) }
                } finally {
                    mutable.update { it.copy(busy = false) }
                }
            }
        }
    }
