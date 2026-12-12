package com.gaiaframework.gaia.feature.media

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.MediaCreationRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.LibraryUpload
import com.gaiaframework.gaia.core.model.MediaItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class CreationState(
    val catalogs: Map<String, List<GenerationModel>> = emptyMap(),
    val catalogFailures: Set<String> = emptySet(),
    val kind: String? = null,
    val draft: GenerationDraft? = null,
    val library: List<MediaItem> = emptyList(),
    val more: String? = null,
    val loadingLibrary: Boolean = false,
    val busy: Boolean = false,
    val uploads: List<LibraryUpload> = emptyList(),
    val uploadAsReference: Boolean = false,
    val savingUploads: Boolean = false,
    val message: String = "",
    val revision: Long = 0,
    val result: MediaItem? = null,
    val editor: MediaItem? = null,
    val preparing: Boolean = false,
    val document: String? = null,
    val edits: String = "{}",
)

@HiltViewModel
class MediaCreationViewModel
    @Inject
    constructor(
        private val creation: MediaCreationRepository,
        private val media: MediaRepository,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(CreationState())
        internal val state = mutable.asStateFlow()
        private var listing: Job? = null
        private var preparation: Job? = null
        private var rendering: Job? = null
        private val drafts = mutableMapOf<String, Pair<String, String>>()

        init {
            listOf("image", "video").forEach(::discover)
        }

        internal fun discover(kind: String) {
            mutable.update { it.copy(catalogFailures = it.catalogFailures - kind) }
            viewModelScope.launch {
                attempt({ creation.models(kind) }, { models -> mutable.update { it.copy(catalogs = it.catalogs + (kind to models)) } }) {
                    mutable.update { it.copy(catalogFailures = it.catalogFailures + kind) }
                }
            }
        }

        internal fun open(kind: String) {
            val models = mutable.value.catalogs[kind].orEmpty()
            val model =
                if (kind ==
                    "video"
                ) {
                    models.firstOrNull { it.capabilities.referenceImages } ?: models.firstOrNull()
                } else {
                    models.firstOrNull()
                }
            if (model == null || mutable.value.busy) return
            mutable.update {
                it.copy(
                    kind = kind,
                    result = null,
                    draft = GenerationDraft(model),
                    library = emptyList(),
                    more = null,
                    message = "",
                )
            }
            loadLibrary()
        }

        internal fun loadLibrary(more: Boolean = false) {
            val cursor = if (more) mutable.value.more ?: return else null
            listing?.cancel()
            mutable.update { it.copy(loadingLibrary = true) }
            listing =
                viewModelScope.launch {
                    attempt({ media.mediaPage(type = "image".takeIf { mutable.value.kind == "image" }, cursor = cursor) }, { page ->
                        mutable.update {
                            it.copy(
                                library = (it.library + page.items).distinctBy(MediaItem::id),
                                more = page.nextCursor,
                                loadingLibrary = false,
                            )
                        }
                    }) { mutable.update { it.copy(message = "Could not load saved media.", loadingLibrary = false) } }
                }
        }

        internal fun change(draft: GenerationDraft) {
            if (!mutable.value.busy && !mutable.value.savingUploads) mutable.update { it.copy(draft = draft) }
        }

        internal fun closeComposer() {
            if (mutable.value.savingUploads) return
            listing?.cancel()
            mutable.update { it.copy(kind = null, draft = null, result = null, uploads = emptyList()) }
        }

        internal fun generate() {
            val current = mutable.value
            val kind = current.kind ?: return
            val request = current.draft?.request(kind) ?: return
            if (current.busy || current.savingUploads || current.uploads.isNotEmpty()) return
            mutable.update { it.copy(busy = true, message = "Generating " + kind + "…") }
            rendering =
                viewModelScope.launch {
                    attempt({ creation.generate(kind, request) }, { saved ->
                        mutable.update { state ->
                            val preview = saved.firstOrNull()?.takeIf { kind == "video" && state.kind == kind }
                            state.copy(
                                busy = false,
                                kind = state.kind.takeIf { preview != null },
                                draft = state.draft.takeIf { preview != null },
                                result = preview,
                                library = (saved + state.library).distinctBy(MediaItem::id),
                                revision = state.revision + 1,
                                message = "Saved to your library.",
                            )
                        }
                        if (kind == "video") notify(saved.first().id, request.prompt)
                    }) { error ->
                        val failed = generationFailure(error)
                        mutable.update { it.copy(busy = false, message = failed) }
                        if (kind == "video") notify(null, failed)
                    }
                }
        }

        internal fun stopWaiting() {
            rendering?.cancel()
            mutable.update { it.copy(busy = false, message = "Stopped waiting. A submitted render may still finish at the provider.") }
        }

        internal fun createAnother() {
            mutable.update { it.copy(result = null, message = "") }
        }

        private val notify: suspend (String?, String) -> Unit = { id, preview ->
            attempt({ creation.notifyVideo(id, preview) }, {}) {
                mutable.update { it.copy(message = it.message + " Notification delivery failed.") }
            }
        }

        internal fun chooseUploads(
            uris: List<String>,
            references: Boolean,
        ) {
            if (uris.isEmpty() || mutable.value.savingUploads) return
            mutable.update { it.copy(savingUploads = true, uploadAsReference = references, message = "") }
            viewModelScope.launch {
                val files = mutableListOf<LibraryUpload>()
                var failed = false
                uris.distinct().forEach { uri -> attempt({ creation.describe(uri) }, { files += it }) { failed = true } }
                mutable.update {
                    it.copy(
                        uploads = files,
                        savingUploads = false,
                        message = if (failed) "Choose PNG, JPEG or WebP images." else "",
                    )
                }
            }
        }

        internal fun rename(
            index: Int,
            name: String,
        ) {
            mutable.update { state ->
                state.copy(
                    uploads =
                        state.uploads.mapIndexed { i, file ->
                            if (i ==
                                index
                            ) {
                                file.copy(name = name.take(160))
                            } else {
                                file
                            }
                        },
                )
            }
        }

        internal fun dismissUploads() {
            if (!mutable.value.savingUploads) mutable.update { it.copy(uploads = emptyList()) }
        }

        internal fun saveUploads() {
            val current = mutable.value
            if (current.savingUploads || current.uploads.isEmpty()) return
            mutable.update { it.copy(savingUploads = true) }
            viewModelScope.launch {
                val failed = mutableListOf<LibraryUpload>()
                for (file in current.uploads) {
                    if (current.uploadAsReference && mutable.value.draft?.canAdd("image") != true) {
                        failed.add(file)
                    } else {
                        attempt({ creation.upload(file) }, { item ->
                            mutable.update { state ->
                                state.copy(
                                    revision = state.revision + 1,
                                    library = (listOf(item) + state.library).distinctBy(MediaItem::id),
                                    draft = if (current.uploadAsReference) state.draft?.add(item) else state.draft,
                                )
                            }
                        }) { failed.add(file) }
                    }
                }
                val message =
                    if (failed.isEmpty()) {
                        "Images saved to your library."
                    } else {
                        "Some images could not be saved. Check reference limits and the 20 MB file limit."
                    }
                mutable.update { it.copy(uploads = failed, savingUploads = false, message = message) }
            }
        }

        internal val source = media::media

        internal fun openEditor(item: MediaItem) {
            preparation?.cancel()
            val saved = drafts[item.id]
            mutable.update {
                it.copy(
                    editor = item,
                    document = saved?.first,
                    edits = saved?.second ?: "{}",
                    preparing = false,
                    message = "",
                )
            }
        }

        internal fun prepareLayers() {
            val item = mutable.value.editor ?: return
            if (mutable.value.preparing) return
            mutable.update { it.copy(preparing = true) }
            preparation =
                viewModelScope.launch {
                    attempt({ creation.layerDocument(item.id) }, { svg ->
                        drafts[item.id] = svg to "{}"
                        mutable.update { it.copy(document = svg, edits = "{}", preparing = false) }
                    }) { mutable.update { it.copy(message = "Could not prepare editable layers.", preparing = false) } }
                }
        }

        internal fun restoreDraft(
            svg: String,
            edits: String,
        ) {
            preparation?.cancel()
            mutable.update { it.copy(document = svg, edits = edits, preparing = false) }
            rememberDraft(svg, edits)
        }

        internal fun rememberDraft(
            svg: String,
            edits: String,
        ) {
            val item = mutable.value.editor ?: return
            drafts[item.id] = svg to edits
        }

        internal fun closeEditor() {
            preparation?.cancel()
            mutable.update { it.copy(editor = null, document = null, edits = "{}", preparing = false) }
        }
    }

// Repository adapters may fail during selection, decoding, or transport. Preserve cancellation across this UI boundary.
@Suppress("TooGenericExceptionCaught")
private suspend fun <T> attempt(
    block: suspend () -> T,
    success: suspend (T) -> Unit,
    failure: suspend (Exception) -> Unit,
) {
    val result =
        try {
            block()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            failure(exception)
            return
        }
    success(result)
}

private fun generationFailure(error: Exception): String =
    when {
        error !is GaiaServiceException ->
            "Generation could not be confirmed. Check your library before trying again."
        error.statusCode == 401 && error.errorCode == "video_provider_rejected" ->
            "The video provider rejected its credential. Choose another provider."
        error.statusCode == 401 -> "Your session expired. Sign in again."
        else -> "Generation failed. Check your library before trying again."
    }
