package com.gaiaframework.gaia.feature.media

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.MediaItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MediaUiState(
    val query: String = "",
    val type: String? = null,
    val oldestFirst: Boolean = false,
    val nextCursor: String? = null,
    val loadingMore: Boolean = false,
    val pageError: Boolean = false,
    val removing: Boolean = false,
    val items: List<MediaItem> = emptyList(),
    val selected: MediaItem? = null,
    val openingId: String? = null,
    val pendingDelete: MediaItem? = null,
    val export: MediaExport? = null,
    val grid: Boolean = true,
    val fullscreen: Boolean = false,
    val loading: Boolean = true,
    val activeDownloadId: String? = null,
    val previewLoading: Boolean = false,
    val previewError: String? = null,
    val itemFailure: MediaItemFailure? = null,
)

enum class MediaItemFailure { EXPORT, REMOVE, DELETE, IN_USE }

sealed interface MediaAction {
    sealed interface Local : MediaAction

    sealed interface Remote : MediaAction

    data class Open(
        val id: String,
    ) : Remote

    sealed interface Browse : Remote

    data class Search(
        val query: String,
    ) : Browse

    data class Filter(
        val type: String?,
    ) : Browse

    data class Sort(
        val oldestFirst: Boolean,
    ) : Browse

    data object ClearFilters : Browse

    data object LoadMore : Browse

    data class RemoveFromLibrary(
        val item: MediaItem,
    ) : Remote

    data object Refresh : Browse

    data class Select(
        val item: MediaItem,
    ) : Remote

    data object CloseDetail : Local

    data object ToggleLayout : Local

    data object ToggleFullscreen : Remote

    data class Export(
        val item: MediaItem,
    ) : Remote

    data object ExportHandled : Local

    data class RequestDelete(
        val item: MediaItem,
    ) : Local

    data object DismissDelete : Local

    data object ConfirmDelete : Remote

    data object RetryItem : MediaAction
}

@HiltViewModel
class MediaViewModel
    @Inject
    constructor(
        private val repository: MediaRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(MediaUiState())
        private var pageJob: Job? = null
        private var previewJob: Job? = null
        private var previewGeneration = 0L
        val state = mutableState.asStateFlow()

        init {
            refresh()
        }

        fun onAction(action: MediaAction) {
            when (action) {
                MediaAction.RetryItem -> retryItem()
                is MediaAction.Local -> handleLocal(action)
                is MediaAction.Remote -> handleRemote(action)
            }
        }

        private fun handleLocal(action: MediaAction.Local) {
            when (action) {
                MediaAction.CloseDetail -> closeDetail()
                MediaAction.ToggleLayout -> mutableState.update { it.copy(grid = !it.grid) }
                MediaAction.ExportHandled -> mutableState.update { it.copy(export = null) }
                is MediaAction.RequestDelete -> mutableState.update { it.copy(pendingDelete = action.item) }
                MediaAction.DismissDelete -> mutableState.update { it.copy(pendingDelete = null) }
            }
        }

        private fun closeDetail() {
            previewGeneration++
            previewJob?.cancel()
            mutableState.update {
                it.copy(
                    itemFailure = null,
                    selected = null,
                    openingId = null,
                    fullscreen = false,
                    previewLoading = false,
                    previewError = null,
                )
            }
        }

        private fun toggleFullscreen() {
            val current = mutableState.value
            mutableState.update { it.copy(fullscreen = !it.fullscreen) }
            if (!current.fullscreen) current.selected?.takeIf { it.type == "video" }?.let { selectMedia(it, fullscreen = true) }
        }

        private fun selectMedia(
            item: MediaItem,
            fullscreen: Boolean = false,
        ) {
            val generation = ++previewGeneration
            previewJob?.cancel()
            val playback = item.type in setOf("audio", "video")
            mutableState.update {
                it.copy(
                    openingId = null,
                    itemFailure = null,
                    selected = if (playback) item.copy(previewUrl = null) else item,
                    fullscreen = fullscreen,
                    previewLoading = playback,
                    previewError = null,
                )
            }
            if (!playback) return
            previewJob = viewModelScope.launch { resolvePreview(item, generation) }
        }

        private suspend fun resolvePreview(
            item: MediaItem,
            generation: Long,
        ) {
            val result = runCatching { repository.media(item.id).also { check(it.id == item.id && it.type == item.type) } }
            currentCoroutineContext().ensureActive()
            if (generation != previewGeneration || mutableState.value.selected?.id != item.id) return
            result
                .onSuccess { fresh -> mutableState.update { it.copy(selected = fresh, previewLoading = false) } }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    mutableState.update { it.copy(previewLoading = false, previewError = "Media preview is temporarily unavailable.") }
                }
        }

        private fun openMedia(id: String) {
            val generation = ++previewGeneration
            previewJob?.cancel()
            mutableState.update {
                it.copy(
                    openingId = id,
                    itemFailure = null,
                    selected = null,
                    pendingDelete = null,
                    fullscreen = false,
                    previewLoading = true,
                    previewError = null,
                )
            }
            previewJob =
                viewModelScope.launch {
                    val result = runCatching { repository.media(id).also { check(it.id == id) } }
                    currentCoroutineContext().ensureActive()
                    if (generation == previewGeneration) {
                        result
                            .onSuccess { item ->
                                mutableState.update { it.copy(selected = item, openingId = null, previewLoading = false) }
                            }.onFailure {
                                mutableState.update { it.copy(previewLoading = false) }
                            }
                    }
                }
        }

        private fun handleRemote(action: MediaAction.Remote) {
            when (action) {
                is MediaAction.Open -> openMedia(action.id)
                is MediaAction.Select -> selectMedia(action.item)
                MediaAction.ToggleFullscreen -> toggleFullscreen()
                is MediaAction.Browse -> browse(action)
                is MediaAction.RemoveFromLibrary -> remove(action.item, permanent = false)
                is MediaAction.Export -> export(action.item)
                MediaAction.ConfirmDelete -> mutableState.value.pendingDelete?.let { remove(it, permanent = true) }
            }
        }

        private fun browse(action: MediaAction.Browse) {
            when (action) {
                is MediaAction.Search -> {
                    mutableState.update { it.copy(query = action.query) }
                    refresh(debounce = true)
                }
                is MediaAction.Filter -> {
                    mutableState.update { it.copy(type = action.type) }
                    refresh()
                }
                is MediaAction.Sort -> {
                    if (action.oldestFirst == state.value.oldestFirst) return
                    mutableState.update { it.copy(oldestFirst = action.oldestFirst) }
                    refresh()
                }
                MediaAction.ClearFilters -> {
                    mutableState.update { it.copy(query = "", type = null) }
                    refresh()
                }
                MediaAction.Refresh -> refresh()
                MediaAction.LoadMore -> loadMore()
            }
        }

        private fun refresh(debounce: Boolean = false) {
            pageJob?.cancel()
            mutableState.update {
                it.copy(items = emptyList(), nextCursor = null, loading = true, loadingMore = false, pageError = false)
            }
            pageJob =
                viewModelScope.launch {
                    if (debounce) delay(250)
                    loadPage(null)
                }
        }

        private fun loadMore() {
            val cursor = mutableState.value.nextCursor ?: return
            if (pageJob?.isActive == true) return
            mutableState.update { it.copy(loadingMore = true, pageError = false) }
            pageJob = viewModelScope.launch { loadPage(cursor) }
        }

        private suspend fun loadPage(cursor: String?) {
            val filter = mutableState.value
            try {
                val page = repository.mediaPage(filter.query.trim().ifEmpty { null }, filter.type, cursor, filter.oldestFirst)
                currentCoroutineContext().ensureActive()
                mutableState.update {
                    it.copy(
                        items = (it.items + page.items).distinctBy(MediaItem::id),
                        nextCursor = page.nextCursor?.takeUnless { next -> next == cursor },
                        loading = false,
                        loadingMore = false,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                mutableState.update { it.copy(loading = false, loadingMore = false, pageError = true) }
            }
        }

        private fun retryItem() {
            val current = mutableState.value
            val item = current.selected ?: return
            when (current.itemFailure) {
                MediaItemFailure.EXPORT -> export(item)
                MediaItemFailure.REMOVE -> remove(item, permanent = false)
                MediaItemFailure.DELETE -> onAction(MediaAction.RequestDelete(item))
                MediaItemFailure.IN_USE, null -> Unit
            }
        }

        private fun export(item: MediaItem) {
            if (mutableState.value.activeDownloadId != null) return
            viewModelScope.launch {
                mutableState.update { it.copy(activeDownloadId = item.id, itemFailure = null) }
                runCatching { repository.export(item.id) }
                    .onSuccess { export -> mutableState.update { it.copy(export = export, activeDownloadId = null) } }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        mutableState.update {
                            it.copy(
                                activeDownloadId = null,
                                itemFailure =
                                    if (it.selected?.id ==
                                        item.id
                                    ) {
                                        MediaItemFailure.EXPORT
                                    } else {
                                        it.itemFailure
                                    },
                            )
                        }
                    }
            }
        }

        private fun removalFailure(
            permanent: Boolean,
            error: Throwable,
        ): MediaItemFailure =
            when {
                !permanent -> MediaItemFailure.REMOVE
                error.isMediaInUse() -> MediaItemFailure.IN_USE
                else -> MediaItemFailure.DELETE
            }

        private fun remove(
            item: MediaItem,
            permanent: Boolean,
        ) {
            if (mutableState.value.removing) return
            mutableState.update { it.copy(removing = true, itemFailure = null) }
            viewModelScope.launch {
                runCatching {
                    if (permanent) repository.delete(item.id) else repository.removeFromLibrary(item.id)
                }.onSuccess {
                    mutableState.update { state ->
                        state.copy(
                            items = state.items.filterNot { it.id == item.id },
                            selected = state.selected?.takeUnless { it.id == item.id },
                            pendingDelete = null,
                            removing = false,
                        )
                    }
                    if (pageJob?.isActive == true) refresh()
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    val failure = removalFailure(permanent, error)
                    mutableState.update {
                        it.copy(
                            itemFailure = if (it.selected?.id == item.id) failure else it.itemFailure,
                            pendingDelete = null,
                            removing = false,
                        )
                    }
                }
            }
        }
    }

private fun Throwable.isMediaInUse() = this is GaiaServiceException && statusCode == 409 && errorCode == "media_in_use"
